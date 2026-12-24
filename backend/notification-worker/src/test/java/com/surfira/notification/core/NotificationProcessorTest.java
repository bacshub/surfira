package com.surfira.notification.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.model.NotificationMessage;
import com.surfira.notification.model.NotificationStatus;
import com.surfira.notification.model.RecipientType;
import com.surfira.notification.repository.BookingRepository;
import com.surfira.notification.repository.ClaimResult;
import com.surfira.notification.repository.InvalidBookingException;
import com.surfira.notification.repository.NotificationRepository;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NotificationProcessorTest {

  private static final String ID = TestData.BOOKING_ID;

  private final NotificationRepository notifications = mock(NotificationRepository.class);
  private final BookingRepository bookings = mock(BookingRepository.class);
  private final NotificationSender emailSender = mock(NotificationSender.class);
  private final NotificationSender whatsAppSender = mock(NotificationSender.class);
  private final StaffAlerts alerts = mock(StaffAlerts.class);
  private final TestData.MetricsBuffer metrics = TestData.metrics();
  private NotificationProcessor processor;

  private final NotificationMessage msg = TestData.karthikWhatsApp();

  @BeforeEach
  void setUp() {
    when(emailSender.channel()).thenReturn(Channel.EMAIL);
    when(whatsAppSender.channel()).thenReturn(Channel.WHATSAPP);
    processor = new NotificationProcessor(notifications, bookings,
        new RecipientResolver(TestData.email(true), TestData.staff()),
        new SenderRegistry(List.of(emailSender, whatsAppSender)),
        new BackoffPolicy(TestData.worker()), alerts, metrics.metrics, TestData.worker(), TestData.CLOCK);
    when(bookings.find(ID)).thenReturn(Optional.of(TestData.booking()));
    when(alerts.send(any(), any(), anyInt(), any(), any())).thenReturn(true);
  }

  private void claimedAs(int attempt) {
    when(notifications.claim(eq(ID), eq(msg.notificationId()), any(), any()))
        .thenReturn(new ClaimResult.Claimed(attempt));
  }

  @Test
  void sentNotificationIsRecordedAndRemovedFromTheQueue() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.Sent("wamid.1"));

    ProcessOutcome outcome = processor.process(msg);

    assertThat(outcome).isEqualTo(ProcessOutcome.done());
    verify(notifications).markSent(ID, msg.notificationId(), "wamid.1", TestData.NOW);
    verifyNoInteractions(alerts);
    assertThat(metrics.text()).contains("\"Sent\":1.0");
  }

  @Test
  void senderGetsTheResolvedStaffNumberAndAttempt() {
    claimedAs(2);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.Sent("wamid.1"));

    processor.process(msg);

    var ctx = ArgumentCaptor.forClass(NotificationContext.class);
    verify(whatsAppSender).send(ctx.capture());
    assertThat(ctx.getValue().recipientAddress()).isEqualTo("+919632189321");
    assertThat(ctx.getValue().attempt()).isEqualTo(2);
  }

  @Test
  void retryableFailuresBackOff5Then10Then20Seconds() {
    when(whatsAppSender.send(any())).thenReturn(new SendResult.RetryableFailure("WHATSAPP_130429", "Rate limit"));

    claimedAs(1);
    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(5)));
    claimedAs(2);
    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(10)));
    claimedAs(3);
    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(20)));

    verify(notifications, org.mockito.Mockito.times(3))
        .markRetry(ID, msg.notificationId(), "WHATSAPP_130429", "Rate limit", TestData.NOW);
    verify(notifications, never()).markFailed(anyString(), anyString(), anyString(), anyString(), any());
    verifyNoInteractions(alerts);
  }

  @Test
  void fourthFailedAttemptMarksFailedAndAlertsStaff() {
    claimedAs(4);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.RetryableFailure("WHATSAPP_130429", "Rate limit"));

    ProcessOutcome outcome = processor.process(msg);

    assertThat(outcome).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(ID, msg.notificationId(), "WHATSAPP_130429", "Rate limit", TestData.NOW);
    verify(alerts).send(eq(msg), any(Booking.class), eq(4), eq("WHATSAPP_130429"), eq("Rate limit"));
    verify(notifications, never()).markRetry(anyString(), anyString(), anyString(), anyString(), any());
    assertThat(metrics.text()).contains("\"Kind\":\"Exhausted\"");
  }

  @Test
  void permanentFailureSkipsRetriesAndAlertsStaff() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.PermanentFailure("WHATSAPP_131026", "Undeliverable"));

    ProcessOutcome outcome = processor.process(msg);

    assertThat(outcome).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(ID, msg.notificationId(), "WHATSAPP_131026", "Undeliverable", TestData.NOW);
    verify(alerts).send(eq(msg), any(Booking.class), eq(1), eq("WHATSAPP_131026"), eq("Undeliverable"));
  }

  @Test
  void duplicateDeliveryIsSkipped() {
    when(notifications.claim(any(), any(), any(), any()))
        .thenReturn(new ClaimResult.AlreadyDone(NotificationStatus.SENT));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verifyNoInteractions(bookings, alerts);
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void failedAlertKeepsTheMessageInTheQueue() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.PermanentFailure("WHATSAPP_131026", "Undeliverable"));
    when(alerts.send(any(), any(), anyInt(), any(), any())).thenReturn(false);

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofMinutes(5)));
  }

  @Test
  void pendingAlertIsSentWithoutSendingTheNotificationAgain() {
    when(notifications.claim(any(), any(), any(), any()))
        .thenReturn(new ClaimResult.AlertPending(5, "WHATSAPP_130429", "Rate limit"));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(alerts).send(eq(msg), any(Booking.class), eq(4), eq("WHATSAPP_130429"), eq("Rate limit"));
    verify(whatsAppSender, never()).send(any());
    verify(notifications, never()).markFailed(any(), any(), any(), any(), any());
    assertThat(metrics.text()).doesNotContain("Failed");
  }

  @Test
  void pendingAlertThatFailsAgainIsRetried() {
    when(notifications.claim(any(), any(), any(), any())).thenReturn(new ClaimResult.AlertPending(4, "X", "y"));
    when(alerts.send(any(), any(), anyInt(), any(), any())).thenReturn(false);

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofMinutes(5)));
  }

  @Test
  void busyNotificationIsRetriedAfterTheLease() {
    when(notifications.claim(any(), any(), any(), any())).thenReturn(new ClaimResult.Busy());

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(60)));
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void missingNotificationRecordIsKeptForTheDeadLetterQueue() {
    when(notifications.claim(any(), any(), any(), any())).thenReturn(new ClaimResult.NotFound());

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(30)));
    verifyNoInteractions(alerts);
  }

  @Test
  void unusableNotificationRecordIsKeptForTheDeadLetterQueue() {
    when(notifications.claim(any(), any(), any(), any())).thenReturn(new ClaimResult.Unusable("no status"));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.retryAfter(Duration.ofSeconds(30)));
    verifyNoInteractions(alerts);
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void missingBookingFailsAndAlertsStaffWithoutBookingDetails() {
    claimedAs(1);
    when(bookings.find(ID)).thenReturn(Optional.empty());

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(eq(ID), eq(msg.notificationId()), eq("BOOKING_NOT_FOUND"), anyString(), any());
    verify(alerts).send(eq(msg), isNull(), eq(1), eq("BOOKING_NOT_FOUND"), anyString());
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void invalidBookingFailsAtOnceAndAlertsStaffWithWhatCouldBeRead() {
    claimedAs(1);
    Booking partial = TestData.booking();
    when(bookings.find(ID)).thenThrow(new InvalidBookingException(partial, "The booking has no date"));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(ID, msg.notificationId(), "INVALID_BOOKING", "The booking has no date", TestData.NOW);
    verify(alerts).send(msg, partial, 1, "INVALID_BOOKING", "The booking has no date");
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void missingPhoneFailsTheCustomerWhatsAppAtOnce() {
    var customer = TestData.message(Channel.WHATSAPP, RecipientType.CUSTOMER, "CUSTOMER", "customer",
        "booking_received_customer");
    when(notifications.claim(any(), eq(customer.notificationId()), any(), any())).thenReturn(new ClaimResult.Claimed(1));
    when(bookings.find(ID)).thenReturn(Optional.of(withoutPhone()));

    assertThat(processor.process(customer)).isEqualTo(ProcessOutcome.done());
    verify(alerts).send(eq(customer), any(Booking.class), eq(1), eq("MISSING_ADDRESS"),
        eq("The booking has no phone number"));
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void missingCustomerPhoneDoesNotStopStaffAlerts() {
    claimedAs(1);
    when(bookings.find(ID)).thenReturn(Optional.of(withoutPhone()));
    when(whatsAppSender.send(any())).thenReturn(new SendResult.Sent("wamid.1"));

    processor.process(msg);

    verify(whatsAppSender).send(any());
    verifyNoInteractions(alerts);
  }

  @Test
  void attemptLimitStillAlertsStaffWhenTheBookingCannotBeRead() {
    claimedAs(5);
    when(bookings.find(ID)).thenThrow(new IllegalStateException("DynamoDB unavailable"));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(alerts).send(eq(msg), isNull(), eq(4), eq("ATTEMPTS_EXHAUSTED"), anyString());
  }

  private static Booking withoutPhone() {
    Booking b = TestData.booking();
    return new Booking(b.bookingId(), b.courseSlug(), b.courseName(), b.customerName(), null, b.email(), b.date(),
        b.whatsappConsent(), b.createdAt());
  }

  @Test
  void attemptBeyondTheLimitFailsWithoutSending() {
    claimedAs(5);  // earlier attempts crashed before recording an outcome

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(eq(ID), eq(msg.notificationId()), eq("ATTEMPTS_EXHAUSTED"), anyString(), any());
    verify(alerts).send(eq(msg), any(Booking.class), eq(4), eq("ATTEMPTS_EXHAUSTED"), anyString());
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void staffMessageAddressedToTheCustomerIsRefusedWithoutSending() {
    refusesMismatch(TestData.message(Channel.WHATSAPP, RecipientType.STAFF, "CUSTOMER", "customer",
        "booking_received_customer"));
  }

  @Test
  void customerMessageAddressedToStaffIsRefusedWithoutSending() {
    refusesMismatch(TestData.message(Channel.WHATSAPP, RecipientType.CUSTOMER, "STAFF_KARTHIK", "karthik",
        "booking_alert_staff"));
  }

  private void refusesMismatch(NotificationMessage mismatch) {
    when(notifications.claim(any(), eq(mismatch.notificationId()), any(), any())).thenReturn(new ClaimResult.Claimed(1));

    assertThat(processor.process(mismatch)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(eq(ID), eq(mismatch.notificationId()), eq("RECIPIENT_MISMATCH"), anyString(), any());
    verify(alerts).send(eq(mismatch), any(Booking.class), eq(1), eq("RECIPIENT_MISMATCH"), anyString());
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void customerDetailsInProviderErrorsAreMaskedBeforeTheyAreStoredOrSentToStaff() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(
        new SendResult.PermanentFailure("WHATSAPP_100", "Invalid parameter: to=919876543210"));

    processor.process(msg);

    String masked = "Invalid parameter: to=+91******3210";
    verify(notifications).markFailed(ID, msg.notificationId(), "WHATSAPP_100", masked, TestData.NOW);
    verify(alerts).send(eq(msg), any(Booking.class), eq(1), eq("WHATSAPP_100"), eq(masked));
  }

  @Test
  void customerDetailsInRetryErrorsAreMasked() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(
        new SendResult.RetryableFailure("WHATSAPP_131056", "Too many messages to 919876543210"));

    processor.process(msg);

    verify(notifications).markRetry(ID, msg.notificationId(), "WHATSAPP_131056", "Too many messages to +91******3210",
        TestData.NOW);
  }

  @Test
  void unknownRecipientFailsWithoutSending() {
    NotificationMessage unknown = TestData.message(Channel.WHATSAPP, RecipientType.STAFF, "STAFF_NOBODY", "nobody",
        "booking_alert_staff");
    when(notifications.claim(any(), eq(unknown.notificationId()), any(), any())).thenReturn(new ClaimResult.Claimed(1));

    assertThat(processor.process(unknown)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markFailed(eq(ID), eq(unknown.notificationId()), eq("UNKNOWN_RECIPIENT"), anyString(), any());
    verify(alerts).send(eq(unknown), any(Booking.class), anyInt(), eq("UNKNOWN_RECIPIENT"), anyString());
    verify(whatsAppSender, never()).send(any());
  }

  @Test
  void switchedOffChannelIsRecordedAsSkippedNotSent() {
    claimedAs(1);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.Skipped("WhatsApp is switched off"));

    assertThat(processor.process(msg)).isEqualTo(ProcessOutcome.done());
    verify(notifications).markSkipped(ID, msg.notificationId(), "WhatsApp is switched off", TestData.NOW);
    verify(notifications, never()).markSent(any(), any(), any(), any());
    verifyNoInteractions(alerts);
    assertThat(metrics.text()).contains("\"Skipped\":1.0");
  }

  @Test
  void retryMetricHasNoAttemptNumber() {
    claimedAs(2);
    when(whatsAppSender.send(any())).thenReturn(new SendResult.RetryableFailure("WHATSAPP_130429", "Rate limit"));

    processor.process(msg);

    assertThat(metrics.text()).contains("\"Retried\":1.0").doesNotContain("Attempt");
  }
}
