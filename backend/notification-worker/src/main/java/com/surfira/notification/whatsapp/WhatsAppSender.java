package com.surfira.notification.whatsapp;

import com.surfira.notification.config.SecretsProvider;
import com.surfira.notification.config.WhatsAppProperties;
import com.surfira.notification.config.WhatsAppProperties.WaTemplate;
import com.surfira.notification.core.NotificationSender;
import com.surfira.notification.core.SendResult;
import com.surfira.notification.core.UnknownTemplateException;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.support.NotificationMetrics;
import com.surfira.notification.whatsapp.dto.SendMessageRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Sends WhatsApp template messages. The customer gets one only if they gave consent. On an
 * expired token (code 190) it reads the token again from Secrets Manager and retries once.
 * With {@code surfira.whatsapp.enabled: false} it only logs.
 */
@Component
public class WhatsAppSender implements NotificationSender {

  private static final Logger log = LoggerFactory.getLogger(WhatsAppSender.class);

  private final WhatsAppProperties props;
  private final WhatsAppCloudClient client;
  private final WhatsAppTemplateMapper mapper;
  private final WhatsAppErrorClassifier classifier;
  private final SecretsProvider secrets;
  private final NotificationMetrics metrics;

  public WhatsAppSender(WhatsAppProperties props, WhatsAppCloudClient client, WhatsAppTemplateMapper mapper,
      WhatsAppErrorClassifier classifier, SecretsProvider secrets, NotificationMetrics metrics) {
    this.props = props;
    this.client = client;
    this.mapper = mapper;
    this.classifier = classifier;
    this.secrets = secrets;
    this.metrics = metrics;
  }

  @Override
  public Channel channel() {
    return Channel.WHATSAPP;
  }

  @Override
  public SendResult send(NotificationContext ctx) {
    if (!props.enabled()) {
      log.info("WhatsApp disabled, skipping {}", ctx.message().notificationId());
      return new SendResult.Skipped("WhatsApp is switched off");
    }
    if (ctx.message().isForCustomer() && !ctx.booking().whatsappConsent()) {
      return new SendResult.PermanentFailure("NO_WHATSAPP_CONSENT", "The customer did not agree to WhatsApp messages");
    }
    Map.Entry<String, WaTemplate> template = props.templates().entrySet().stream()
        .filter(e -> e.getValue().name().equals(ctx.message().template()))
        .findFirst()
        .orElse(null);
    if (template == null) {
      return new SendResult.PermanentFailure("UNKNOWN_TEMPLATE", "WhatsApp template '" + ctx.message().template()
          + "' is not configured");
    }

    SendMessageRequest request;
    try {
      request = SendMessageRequest.template(ctx.recipientAddress().replaceAll("\\D", ""), template.getValue().name(),
          template.getValue().language(), mapper.parameters(template.getKey(), ctx.booking()));
    } catch (UnknownTemplateException e) {
      return new SendResult.PermanentFailure("UNKNOWN_TEMPLATE", e.getMessage());
    }

    long start = System.nanoTime();
    try {
      WhatsAppResponse response = client.send(request, secrets.get(props.accessTokenSecret()));
      if (response instanceof WhatsAppResponse.Rejected r && r.code() != null
          && r.code() == WhatsAppErrorClassifier.TOKEN_EXPIRED) {
        log.warn("WhatsApp access token rejected; reading it again from Secrets Manager");
        secrets.invalidate(props.accessTokenSecret());
        response = client.send(request, secrets.get(props.accessTokenSecret()));
      }
      return classifier.classify(response);
    } catch (SdkException e) {
      return new SendResult.RetryableFailure("SECRETS_UNAVAILABLE", "Could not read the WhatsApp access token: "
          + e.getMessage());
    } finally {
      metrics.providerLatency(Channel.WHATSAPP, (System.nanoTime() - start) / 1_000_000);
    }
  }
}
