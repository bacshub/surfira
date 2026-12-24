package com.surfira.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import com.surfira.notification.core.RecipientResolver;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.RecipientType;
import com.surfira.notification.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;

class FailureAlertServiceTest {

  private final NotificationRepository notifications = mock(NotificationRepository.class);
  private final SesMailer mailer = mock(SesMailer.class);
  private final TestData.MetricsBuffer metrics = TestData.metrics();
  private final FailureAlertService service = new FailureAlertService(notifications,
      new EmailTemplateRenderer(TestData.email(true), TestData.worker(), TestData.contact()), mailer,
      new RecipientResolver(TestData.email(true), TestData.staff()), TestData.email(true), metrics.metrics,
      TestData.CLOCK);

  @Test
  void emailsTheStaffInboxWithTheBookingAndTheError() {
    service.send(TestData.karthikWhatsApp(), TestData.booking(), 4, "WHATSAPP_131026", "Message undeliverable");

    var email = ArgumentCaptor.forClass(RenderedEmail.class);
    verify(mailer).send(eq("staff@surfira.test"), eq("staff@surfira.test"), email.capture(), anyMap());
    assertThat(email.getValue().subject())
        .isEqualTo("Action needed: WhatsApp to Karthik failed for booking BK-20270112-7F3K");
    assertThat(email.getValue().text())
        .contains("WhatsApp to Karthik", "+919632189321", "WHATSAPP_131026: Message undeliverable", "Attempts:     4")
        .contains("Asha Rao", "+91 98765 43210", "asha@example.com", "3 Day Basic Surfing Course", "Tue, 12 Jan 2027")
        .contains("This staff alert did not arrive");
    assertThat(metrics.text()).contains("AlertSent");
  }

  @Test
  void customerFailureTellsStaffToContactTheCustomer() {
    service.send(TestData.customerEmail(), TestData.booking(), 1, "MessageRejectedException", "Address suppressed");

    var email = ArgumentCaptor.forClass(RenderedEmail.class);
    verify(mailer).send(anyString(), anyString(), email.capture(), anyMap());
    assertThat(email.getValue().text()).contains("Contact them directly");
  }

  @Test
  void setupProblemsAreCalledOut() {
    service.send(TestData.karthikWhatsApp(), TestData.booking(), 4, "WHATSAPP_190", "Token expired");

    var email = ArgumentCaptor.forClass(RenderedEmail.class);
    verify(mailer).send(anyString(), anyString(), email.capture(), anyMap());
    assertThat(email.getValue().html()).contains("setup problem");
  }

  @Test
  void alertIsRecordedOnlyAfterSesAcceptsIt() {
    assertThat(service.send(TestData.karthikWhatsApp(), TestData.booking(), 4, "WHATSAPP_131026", "Undeliverable")).isTrue();

    var order = inOrder(mailer, notifications);
    order.verify(mailer).send(any(), any(), any(), any());
    order.verify(notifications).markAlertSent(any(), any(), any());
  }

  @Test
  void anAlertThatCannotBeSentIsReportedAndNotRecorded() {
    when(mailer.send(any(), any(), any(), any())).thenThrow(SdkClientException.create("SES unreachable"));

    assertThat(service.send(TestData.staffEmail(), TestData.booking(), 4, "SdkClientException", "down")).isFalse();

    verify(notifications, never()).markAlertSent(any(), any(), any());
    assertThat(metrics.text()).contains("AlertFailed").doesNotContain("AlertSent");
  }

  @Test
  void aSentAlertIsNotRepeatedWhenRecordingItFails() {
    when(notifications.markAlertSent(any(), any(), any())).thenThrow(SdkClientException.create("DynamoDB unreachable"));

    assertThat(service.send(TestData.staffEmail(), TestData.booking(), 4, "X", "down")).isTrue();
    assertThat(metrics.text()).contains("AlertSent").doesNotContain("AlertFailed");
  }

  @Test
  void alertForABookingWithoutDateOrPhoneStillHasTheOtherDetails() {
    var booking = new Booking(TestData.BOOKING_ID, "3-day-basic", "3 Day Basic Surfing Course", "Asha Rao", null,
        "asha@example.com", null, true, null);
    var customer = TestData.message(Channel.WHATSAPP, RecipientType.CUSTOMER, "CUSTOMER", "customer",
        "booking_received_customer");

    assertThat(service.send(customer, booking, 1, "MISSING_ADDRESS", "The booking has no phone number")).isTrue();

    var email = ArgumentCaptor.forClass(RenderedEmail.class);
    verify(mailer).send(anyString(), anyString(), email.capture(), anyMap());
    assertThat(email.getValue().text()).contains("Sent to:  missing", "MISSING_ADDRESS: The booking has no phone number",
        "Asha Rao", "asha@example.com", "Contact them directly").doesNotContain("null");
  }

  @Test
  void alertWorksWithoutABookingRecord() {
    service.send(TestData.karthikWhatsApp(), null, 1, "BOOKING_NOT_FOUND", "Booking record missing");

    var email = ArgumentCaptor.forClass(RenderedEmail.class);
    verify(mailer).send(anyString(), anyString(), email.capture(), anyMap());
    assertThat(email.getValue().text()).contains("The booking record BK-20270112-7F3K was not found or could not be read.");
  }
}
