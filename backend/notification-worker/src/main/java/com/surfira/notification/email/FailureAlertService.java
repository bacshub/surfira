package com.surfira.notification.email;

import com.surfira.notification.config.EmailProperties;
import com.surfira.notification.core.RecipientResolver;
import com.surfira.notification.core.StaffAlerts;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.BookingView;
import com.surfira.notification.model.NotificationMessage;
import com.surfira.notification.repository.NotificationRepository;
import com.surfira.notification.support.NotificationMetrics;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Emails the staff inbox when a notification fails for good. The email is sent directly through
 * SES, not through the queue. The alert is recorded as sent only after SES accepts it, so a
 * failed alert can be tried again; in rare cases staff may get the same alert twice. This service
 * never throws: if the alert can't be sent, it records the {@code AlertFailed} metric and returns
 * false, and the caller keeps the message in the queue to try again later.
 */
@Service
public class FailureAlertService implements StaffAlerts {

  private static final Logger log = LoggerFactory.getLogger(FailureAlertService.class);
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("d MMM yyyy, h:mm:ss a 'IST'", Locale.ENGLISH).withZone(ZoneId.of("Asia/Kolkata"));

  /** Error codes that point at our setup rather than at this one message. */
  static final Set<String> SETUP_PROBLEMS = Set.of(
      "WHATSAPP_190", "WHATSAPP_131030", "SECRETS_UNAVAILABLE", "UNKNOWN_TEMPLATE", "TEMPLATE_ERROR",
      "UNKNOWN_RECIPIENT", "RECIPIENT_MISMATCH", "SendingPausedException", "AccountSuspendedException",
      "MailFromDomainNotVerifiedException", "NotFoundException");

  private final NotificationRepository notifications;
  private final EmailTemplateRenderer renderer;
  private final SesMailer mailer;
  private final RecipientResolver recipients;
  private final EmailProperties emailProps;
  private final NotificationMetrics metrics;
  private final Clock clock;

  public FailureAlertService(NotificationRepository notifications, EmailTemplateRenderer renderer, SesMailer mailer,
      RecipientResolver recipients, EmailProperties emailProps, NotificationMetrics metrics, Clock clock) {
    this.notifications = notifications;
    this.renderer = renderer;
    this.mailer = mailer;
    this.recipients = recipients;
    this.emailProps = emailProps;
    this.metrics = metrics;
    this.clock = clock;
  }

  @Override
  public boolean send(NotificationMessage msg, Booking booking, int attempts, String code, String message) {
    try {
      Instant now = clock.instant();
      RenderedEmail email = renderer.renderFailureAlert(alert(msg, booking, attempts, code, message, now));
      if (!emailProps.enabled()) {
        // Only when both channels are off (local mode): start-up refuses WhatsApp on with email off.
        log.warn("Email is switched off; failure alert only logged: {}", email.subject());
        return true;
      }
      mailer.send(emailProps.staffInbox(), emailProps.replyTo(), email,
          Map.of("template", "notification-failed", "bookingId", msg.bookingId()));
    } catch (RuntimeException e) {
      metrics.alertFailed();
      log.atError().addKeyValue("event", "notification.alert_failed").setCause(e)
          .log("Could not send the failure alert for {}", msg.notificationId());
      return false;
    }
    metrics.alertSent(msg.channel());
    log.atInfo().addKeyValue("event", "notification.alert_sent").log("Failure alert emailed to staff");
    recordAlertSent(msg);
    return true;
  }

  /** The alert is already out, so a failure here is only logged: trying again would email staff twice. */
  private void recordAlertSent(NotificationMessage msg) {
    try {
      notifications.markAlertSent(msg.bookingId(), msg.notificationId(), clock.instant());
    } catch (RuntimeException e) {
      log.warn("Alert sent, but it could not be recorded for {}", msg.notificationId(), e);
    }
  }

  private FailureAlert alert(NotificationMessage msg, Booking booking, int attempts, String code, String message,
      Instant now) {
    String address;
    try {
      address = booking == null ? "unknown" : recipients.resolve(msg, booking);
    } catch (RuntimeException e) {
      address = "not configured";
    }
    if (address == null || address.isBlank()) {
      address = "missing";
    }
    return new FailureAlert(
        msg.bookingId(),
        msg.channel().label(),
        recipients.displayName(msg),
        address,
        msg.template(),
        code,
        message,
        attempts,
        TIME.format(now),
        booking == null ? null : BookingView.of(booking),
        msg.isForCustomer(),
        SETUP_PROBLEMS.contains(code));
  }
}
