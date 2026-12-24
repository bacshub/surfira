package com.surfira.notification.email;

import com.surfira.notification.config.ContactProperties;
import com.surfira.notification.config.EmailProperties;
import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.core.UnknownTemplateException;
import com.surfira.notification.model.BookingView;
import com.surfira.notification.model.NotificationContext;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Renders email templates from {@code templates/email/}: {@code <name>.html} in HTML mode and
 * {@code <name>.txt} in text mode. HTML templates use only escaped output ({@code th:text}), so
 * customer input can't inject markup. Text templates insert values unchanged, which is safe
 * because plain text is shown as it is. Subjects come from configuration, with CR/LF removed
 * from every value so a name can't inject email headers.
 */
@Component
public class EmailTemplateRenderer {

  static final String FAILURE_ALERT_TEMPLATE = "notification-failed";

  private final TemplateEngine html = engine(TemplateMode.HTML, ".html");
  private final TemplateEngine text = engine(TemplateMode.TEXT, ".txt");
  private final EmailProperties emailProps;
  private final WorkerProperties workerProps;
  private final ContactProperties contact;

  public EmailTemplateRenderer(EmailProperties emailProps, WorkerProperties workerProps, ContactProperties contact) {
    this.emailProps = emailProps;
    this.workerProps = workerProps;
    this.contact = contact;
  }

  /** Renders {@code customer-ack} or {@code staff-alert} for a booking. */
  public RenderedEmail render(NotificationContext ctx) {
    String template = ctx.message().template();
    EmailProperties.EmailTemplate config = emailProps.templates().get(template);
    if (config == null) {
      throw new UnknownTemplateException(template);
    }
    BookingView booking = BookingView.of(ctx.booking());
    Context vars = new Context(Locale.ENGLISH);
    vars.setVariable("booking", booking);
    vars.setVariable("contact", contact);

    Map<String, String> values = new LinkedHashMap<>();
    values.put("bookingId", booking.bookingId());
    values.put("course", booking.courseName());
    values.put("date", booking.date());
    values.put("name", booking.customerName());
    return new RenderedEmail(fill(config.subject(), values), html.process(template, vars), text.process(template, vars));
  }

  /** Renders the alert email sent to staff when a notification fails for good. */
  public RenderedEmail renderFailureAlert(FailureAlert alert) {
    Context vars = new Context(Locale.ENGLISH);
    vars.setVariable("alert", alert);
    vars.setVariable("booking", alert.booking());

    Map<String, String> values = new LinkedHashMap<>();
    values.put("channel", alert.channel());
    values.put("recipient", alert.recipientName());
    values.put("bookingId", alert.bookingId());
    return new RenderedEmail(fill(workerProps.failureAlertSubject(), values),
        html.process(FAILURE_ALERT_TEMPLATE, vars), text.process(FAILURE_ALERT_TEMPLATE, vars));
  }

  /** Replaces {key} placeholders with single-line values. */
  static String fill(String pattern, Map<String, String> values) {
    String result = pattern;
    for (var entry : values.entrySet()) {
      result = result.replace("{" + entry.getKey() + "}", singleLine(entry.getValue()));
    }
    return result;
  }

  static String singleLine(String value) {
    return value == null ? "" : value.replaceAll("[\\r\\n]+", " ").trim();
  }

  private static TemplateEngine engine(TemplateMode mode, String suffix) {
    var resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix("templates/email/");
    resolver.setSuffix(suffix);
    resolver.setTemplateMode(mode);
    resolver.setCharacterEncoding("UTF-8");
    resolver.setCacheable(true);
    var engine = new TemplateEngine();
    engine.setTemplateResolver(resolver);
    return engine;
  }
}
