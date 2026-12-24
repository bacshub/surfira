package com.surfira.notification.email;

import com.surfira.notification.config.EmailProperties;
import java.util.Map;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageTag;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

/**
 * Sends one rendered email with the SES v2 {@code SendEmail} API, from the configured sender and
 * configuration set. Used for booking emails and for failure alerts. SES errors are thrown as
 * {@link software.amazon.awssdk.core.exception.SdkException}.
 */
@Component
public class SesMailer {

  private final SesV2Client ses;
  private final EmailProperties props;

  public SesMailer(SesV2Client ses, EmailProperties props) {
    this.ses = ses;
    this.props = props;
  }

  /** Returns the SES message ID. */
  public String send(String to, String replyTo, RenderedEmail email, Map<String, String> tags) {
    var request = SendEmailRequest.builder()
        .fromEmailAddress(props.fromName() + " <" + props.fromAddress() + ">")
        .destination(d -> d.toAddresses(to))
        .replyToAddresses(replyTo)
        .configurationSetName(props.configurationSet())
        .emailTags(tags.entrySet().stream()
            .map(t -> MessageTag.builder().name(t.getKey()).value(tagValue(t.getValue())).build())
            .toList())
        .content(c -> c.simple(m -> m
            .subject(s -> s.data(email.subject()).charset("UTF-8"))
            .body(b -> b
                .html(h -> h.data(email.html()).charset("UTF-8"))
                .text(t -> t.data(email.text()).charset("UTF-8")))))
        .build();
    return ses.sendEmail(request).messageId();
  }

  /** SES tag values allow only ASCII letters, digits, underscores and dashes. */
  static String tagValue(String value) {
    return value == null ? "none" : value.replaceAll("[^A-Za-z0-9_-]", "_");
  }
}
