package com.surfira.notification.email;

import com.surfira.notification.config.EmailProperties;
import com.surfira.notification.core.NotificationSender;
import com.surfira.notification.core.SendResult;
import com.surfira.notification.core.UnknownTemplateException;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.support.NotificationMetrics;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.thymeleaf.exceptions.TemplateEngineException;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Sends booking emails through SES. Staff alerts reply to the customer; customer emails reply
 * to the staff address. With {@code surfira.email.enabled: false} it only logs.
 *
 * <p>SES rejects the whole email if the Reply-To address is malformed, so the customer's address
 * is used there only if it looks like an address. Otherwise replies go to the staff address, and
 * staff still see what the customer typed in the email itself.
 */
@Component
public class SesEmailSender implements NotificationSender {

  private static final Logger log = LoggerFactory.getLogger(SesEmailSender.class);
  static final String STAFF_ALERT = "staff-alert";

  /**
   * The website form's email check (the HTML standard's), plus a dot in the domain. Letters outside
   * ASCII are refused because SES needs them encoded.
   */
  private static final Pattern USABLE_ADDRESS = Pattern.compile(
      "[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"
          + "(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");
  private static final int MAX_ADDRESS_LENGTH = 254;

  private final EmailProperties props;
  private final EmailTemplateRenderer renderer;
  private final SesMailer mailer;
  private final SesErrorClassifier classifier;
  private final NotificationMetrics metrics;

  public SesEmailSender(EmailProperties props, EmailTemplateRenderer renderer, SesMailer mailer,
      SesErrorClassifier classifier, NotificationMetrics metrics) {
    this.props = props;
    this.renderer = renderer;
    this.mailer = mailer;
    this.classifier = classifier;
    this.metrics = metrics;
  }

  @Override
  public Channel channel() {
    return Channel.EMAIL;
  }

  @Override
  public SendResult send(NotificationContext ctx) {
    String template = ctx.message().template();
    if (!props.enabled()) {
      log.info("Email disabled, skipping {}", ctx.message().notificationId());
      return new SendResult.Skipped("Email is switched off");
    }
    RenderedEmail email;
    try {
      email = renderer.render(ctx);
    } catch (UnknownTemplateException e) {
      return new SendResult.PermanentFailure("UNKNOWN_TEMPLATE", e.getMessage());
    } catch (TemplateEngineException e) {
      return new SendResult.PermanentFailure("TEMPLATE_ERROR", e.getMessage());
    }
    String replyTo = replyTo(template, ctx.booking().email());
    long start = System.nanoTime();
    try {
      String messageId = mailer.send(ctx.recipientAddress(), replyTo, email,
          Map.of("template", template, "bookingId", ctx.booking().bookingId()));
      return new SendResult.Sent(messageId);
    } catch (SdkException e) {
      return classifier.classify(e);
    } finally {
      metrics.providerLatency(Channel.EMAIL, (System.nanoTime() - start) / 1_000_000);
    }
  }

  /** The customer's address for a staff alert, if it is usable; the staff address otherwise. */
  private String replyTo(String template, String customerEmail) {
    if (!STAFF_ALERT.equals(template) || customerEmail == null || customerEmail.isBlank()) {
      return props.replyTo();
    }
    String address = customerEmail.strip();
    if (isUsableAddress(address)) {
      return address;
    }
    log.atWarn().addKeyValue("event", "notification.reply_to_fallback")
        .log("The customer's email is not a usable address; replies will go to the staff address");
    return props.replyTo();
  }

  static boolean isUsableAddress(String address) {
    return address.length() <= MAX_ADDRESS_LENGTH && USABLE_ADDRESS.matcher(address).matches();
  }
}
