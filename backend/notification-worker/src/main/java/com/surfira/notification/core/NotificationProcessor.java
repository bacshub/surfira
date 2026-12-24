package com.surfira.notification.core;

import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.core.RecipientResolver.UnknownRecipientException;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.model.NotificationMessage;
import com.surfira.notification.repository.BookingRepository;
import com.surfira.notification.repository.ClaimResult;
import com.surfira.notification.repository.InvalidBookingException;
import com.surfira.notification.repository.NotificationRepository;
import com.surfira.notification.support.Masking;
import com.surfira.notification.support.NotificationMetrics;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Processes one notification: claim it, load the booking, send, record the outcome. A retryable
 * failure is retried with exponential backoff up to {@code max-attempts}; a permanent failure, or
 * the last attempt failing, marks it FAILED and alerts staff.
 */
@Service
public class NotificationProcessor {

  private static final Logger log = LoggerFactory.getLogger(NotificationProcessor.class);

  private final NotificationRepository notifications;
  private final BookingRepository bookings;
  private final RecipientResolver recipients;
  private final SenderRegistry registry;
  private final BackoffPolicy backoff;
  private final StaffAlerts failureAlerts;
  private final NotificationMetrics metrics;
  private final WorkerProperties props;
  private final Clock clock;

  public NotificationProcessor(NotificationRepository notifications, BookingRepository bookings,
      RecipientResolver recipients, SenderRegistry registry, BackoffPolicy backoff,
      StaffAlerts failureAlerts, NotificationMetrics metrics, WorkerProperties props, Clock clock) {
    this.notifications = notifications;
    this.bookings = bookings;
    this.recipients = recipients;
    this.registry = registry;
    this.backoff = backoff;
    this.failureAlerts = failureAlerts;
    this.metrics = metrics;
    this.props = props;
    this.clock = clock;
  }

  public ProcessOutcome process(NotificationMessage msg) {
    ClaimResult claim = notifications.claim(msg.bookingId(), msg.notificationId(), clock.instant(), props.lease());
    if (!(claim instanceof ClaimResult.Claimed claimed)) {
      return notClaimed(msg, claim);
    }
    int attempt = claimed.attempt();

    if (attempt > props.maxAttempts()) {  // earlier attempts crashed before recording an outcome
      return fail(msg, bookingForAlert(msg), attempt - 1, "ATTEMPTS_EXHAUSTED",
          "No outcome recorded after " + props.maxAttempts() + " attempts", "Exhausted");
    }
    if (!msg.recipientMatches()) {  // a bug where the message was created; sending could skip the consent check
      return fail(msg, bookingForAlert(msg), attempt, "RECIPIENT_MISMATCH", "recipientType " + msg.recipientType()
          + " does not match recipientKey '" + msg.recipientKey() + "'", "Permanent");
    }
    Booking booking;
    try {
      booking = bookings.find(msg.bookingId()).orElse(null);
    } catch (InvalidBookingException e) {
      return fail(msg, e.booking(), attempt, "INVALID_BOOKING", e.getMessage(), "Permanent");
    }
    if (booking == null) {
      return fail(msg, null, attempt, "BOOKING_NOT_FOUND", "Booking record missing", "Permanent");
    }
    String address;
    try {
      address = recipients.resolve(msg, booking);
    } catch (UnknownRecipientException e) {
      return fail(msg, booking, attempt, "UNKNOWN_RECIPIENT", e.getMessage(), "Permanent");
    }
    if (address == null || address.isBlank()) {
      return fail(msg, booking, attempt, "MISSING_ADDRESS", "The booking has no "
          + (msg.channel() == Channel.EMAIL ? "email address" : "phone number"), "Permanent");
    }
    var ctx = new NotificationContext(msg, booking, address, attempt);

    SendResult result = registry.forChannel(msg.channel()).send(ctx);
    return switch (result) {
      case SendResult.Sent s -> {
        notifications.markSent(msg.bookingId(), msg.notificationId(), s.providerMessageId(), clock.instant());
        metrics.sent(msg.channel(), msg.template());
        log.atInfo().addKeyValue("event", "notification.sent").addKeyValue("attempt", attempt)
            .addKeyValue("recipient", Masking.recipient(address))
            .addKeyValue("providerMessageId", s.providerMessageId()).log("Notification sent");
        yield ProcessOutcome.done();
      }
      case SendResult.Skipped s -> {
        notifications.markSkipped(msg.bookingId(), msg.notificationId(), s.reason(), clock.instant());
        metrics.skipped(msg.channel());
        log.atInfo().addKeyValue("event", "notification.skipped").log("Notification not sent: {}", s.reason());
        yield ProcessOutcome.done();
      }
      case SendResult.PermanentFailure f -> fail(msg, booking, attempt, f.code(), f.message(), "Permanent");
      case SendResult.RetryableFailure f when attempt >= props.maxAttempts() ->
          fail(msg, booking, attempt, f.code(), f.message(), "Exhausted");
      case SendResult.RetryableFailure f -> {
        String error = Masking.text(f.message());
        notifications.markRetry(msg.bookingId(), msg.notificationId(), f.code(), error, clock.instant());
        var delay = backoff.delayAfter(attempt);
        metrics.retried(msg.channel(), f.code());
        log.atWarn().addKeyValue("event", "notification.retry").addKeyValue("attempt", attempt)
            .addKeyValue("errorCode", f.code()).addKeyValue("retryInSeconds", delay.toSeconds())
            .log("Notification failed, retrying in {} s: {}", delay.toSeconds(), error);
        yield ProcessOutcome.retryAfter(delay);
      }
    };
  }

  private ProcessOutcome notClaimed(NotificationMessage msg, ClaimResult claim) {
    return switch (claim) {
      case ClaimResult.AlreadyDone d -> {
        log.atInfo().addKeyValue("event", "notification.duplicate").addKeyValue("status", d.status())
            .log("Notification already {}, skipping duplicate delivery", d.status());
        yield ProcessOutcome.done();
      }
      case ClaimResult.AlertPending p -> {
        log.atWarn().addKeyValue("event", "notification.alert_retry").log("Staff were not alerted yet, sending the alert");
        yield alertStaff(msg, bookingForAlert(msg), Math.min(p.attempts(), props.maxAttempts()), p.errorCode(), p.errorMessage());
      }
      case ClaimResult.Busy b -> {
        log.atInfo().addKeyValue("event", "notification.busy").log("Another invocation is sending this notification");
        yield ProcessOutcome.retryAfter(props.lease());
      }
      case ClaimResult.NotFound n -> {
        // Retried too, in case the record is written just after the message is queued.
        log.atError().addKeyValue("event", "notification.not_found")
            .log("No notification record; message kept for the dead-letter queue");
        yield ProcessOutcome.setAside();
      }
      case ClaimResult.Unusable u -> {
        log.atError().addKeyValue("event", "notification.unusable_record").addKeyValue("problem", u.problem())
            .log("Notification record can't be claimed ({}); message kept for the dead-letter queue", u.problem());
        yield ProcessOutcome.setAside();
      }
      case ClaimResult.Claimed c -> throw new IllegalArgumentException("Already claimed");
    };
  }

  /**
   * Final failure: record it and alert staff. The message stays in the queue until the alert is sent.
   * Error text from SES or Meta can contain the customer's email or phone, so it is masked first.
   */
  private ProcessOutcome fail(NotificationMessage msg, Booking booking, int attempts, String code, String error,
      String kind) {
    String message = Masking.text(error);
    notifications.markFailed(msg.bookingId(), msg.notificationId(), code, message, clock.instant());
    metrics.failed(msg.channel(), kind);
    log.atError().addKeyValue("event", "notification.failed").addKeyValue("attempt", attempts)
        .addKeyValue("errorCode", code).log("Notification failed for good: {}", message);
    return alertStaff(msg, booking, attempts, code, message);
  }

  /** Whatever can be read of the booking, or null. A bad or unavailable booking must never stop an alert. */
  private Booking bookingForAlert(NotificationMessage msg) {
    try {
      return bookings.find(msg.bookingId()).orElse(null);
    } catch (InvalidBookingException e) {
      return e.booking();
    } catch (RuntimeException e) {
      log.warn("Could not read the booking; alerting staff without its details", e);
      return null;
    }
  }

  private ProcessOutcome alertStaff(NotificationMessage msg, Booking booking, int attempts, String code,
      String message) {
    boolean alerted = failureAlerts.send(msg, booking, attempts, code, message);  // never throws
    return alerted ? ProcessOutcome.done() : ProcessOutcome.retryAfter(props.alertRetryDelay());
  }
}
