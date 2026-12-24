package com.surfira.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import com.surfira.notification.config.SecretsProvider;
import com.surfira.notification.core.SendResult;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.model.RecipientType;
import com.surfira.notification.whatsapp.dto.SendMessageRequest;
import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkException;

class WhatsAppSenderTest {

  private static final String SECRET = "surfira/whatsapp/access-token";

  private final WhatsAppCloudClient client = mock(WhatsAppCloudClient.class);
  private final SecretsProvider secrets = mock(SecretsProvider.class);
  private final WhatsAppSender sender = new WhatsAppSender(
      TestData.whatsApp(URI.create("https://graph.facebook.com"), Duration.ofSeconds(5)), client,
      new WhatsAppTemplateMapper(), new WhatsAppErrorClassifier(), secrets, TestData.metrics().metrics);

  @BeforeEach
  void token() {
    when(secrets.get(SECRET)).thenReturn("token-1", "token-2");
  }

  private static NotificationContext karthik() {
    return new NotificationContext(TestData.karthikWhatsApp(), TestData.booking(), "+919632189321", 1);
  }

  @Test
  void sendsTheStaffTemplateToTheNumberWithoutThePlus() {
    when(client.send(any(), any())).thenReturn(new WhatsAppResponse.Accepted("wamid.1"));

    assertThat(sender.send(karthik())).isEqualTo(new SendResult.Sent("wamid.1"));

    var request = ArgumentCaptor.forClass(SendMessageRequest.class);
    verify(client).send(request.capture(), eq("token-1"));
    assertThat(request.getValue().to()).isEqualTo("919632189321");
    assertThat(request.getValue().template().name()).isEqualTo("booking_alert_staff");
    assertThat(request.getValue().template().components().get(0).parameters()).hasSize(6);
  }

  @Test
  void customerKeyNeedsConsentEvenWhenTheMessageSaysStaff() {
    var msg = TestData.message(Channel.WHATSAPP, RecipientType.STAFF, "CUSTOMER", "customer", "booking_received_customer");
    Booking b = TestData.booking();
    Booking noConsent = new Booking(b.bookingId(), b.courseSlug(), b.courseName(), b.customerName(), b.phoneE164(),
        b.email(), b.date(), false, b.createdAt());

    SendResult result = sender.send(new NotificationContext(msg, noConsent, b.phoneE164(), 1));

    assertThat(result).isInstanceOf(SendResult.PermanentFailure.class);
    assertThat(((SendResult.PermanentFailure) result).code()).isEqualTo("NO_WHATSAPP_CONSENT");
    verify(client, never()).send(any(), any());
  }

  @Test
  void expiredTokenIsReadAgainAndTheCallRetriedOnce() {
    when(client.send(any(), eq("token-1"))).thenReturn(new WhatsAppResponse.Rejected(401, 190, "Token expired"));
    when(client.send(any(), eq("token-2"))).thenReturn(new WhatsAppResponse.Accepted("wamid.2"));

    assertThat(sender.send(karthik())).isEqualTo(new SendResult.Sent("wamid.2"));
    verify(secrets).invalidate(SECRET);
    verify(client, times(2)).send(any(), any());
  }

  @Test
  void stillExpiredAfterRefreshIsRetryable() {
    when(client.send(any(), any())).thenReturn(new WhatsAppResponse.Rejected(401, 190, "Token expired"));

    assertThat(sender.send(karthik())).isInstanceOf(SendResult.RetryableFailure.class);
    verify(client, times(2)).send(any(), any());
  }

  @Test
  void customerWithoutConsentGetsNoWhatsApp() {
    Booking noConsent = new Booking(TestData.BOOKING_ID, "3-day-basic", "3 Day Basic Surfing Course", "Asha Rao",
        "+919876543210", "asha@example.com", TestData.booking().date(), false, TestData.NOW);

    SendResult result = sender.send(new NotificationContext(TestData.customerWhatsApp(), noConsent, "+919876543210", 1));

    assertThat(result).isInstanceOf(SendResult.PermanentFailure.class);
    assertThat(((SendResult.PermanentFailure) result).code()).isEqualTo("NO_WHATSAPP_CONSENT");
    verify(client, never()).send(any(), any());
  }

  @Test
  void unconfiguredTemplateIsPermanent() {
    var msg = TestData.message(Channel.WHATSAPP, RecipientType.STAFF, "STAFF_KARTHIK", "karthik", "marketing_blast");

    SendResult result = sender.send(new NotificationContext(msg, TestData.booking(), "+919632189321", 1));

    assertThat(result).isInstanceOf(SendResult.PermanentFailure.class);
    verify(client, never()).send(any(), any());
  }

  @Test
  void secretsManagerOutageIsRetryable() {
    when(secrets.get(SECRET)).thenThrow(SdkException.builder().message("Secrets Manager down").build());

    SendResult result = sender.send(karthik());

    assertThat(result).isInstanceOf(SendResult.RetryableFailure.class);
    assertThat(((SendResult.RetryableFailure) result).code()).isEqualTo("SECRETS_UNAVAILABLE");
  }

  @Test
  void disabledWhatsAppIsSkipped() {
    var props = TestData.whatsApp(URI.create("https://graph.facebook.com"), Duration.ofSeconds(5));
    var off = new WhatsAppSender(new com.surfira.notification.config.WhatsAppProperties(false, props.apiBaseUrl(),
        props.apiVersion(), props.phoneNumberId(), props.accessTokenSecret(), props.connectTimeout(),
        props.readTimeout(), props.templates()), client, new WhatsAppTemplateMapper(), new WhatsAppErrorClassifier(),
        secrets, TestData.metrics().metrics);

    assertThat(off.send(karthik())).isEqualTo(new SendResult.Skipped("WhatsApp is switched off"));
    verify(client, never()).send(any(), any());
  }
}
