package com.surfira.notification.email;

import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import com.surfira.notification.model.RecipientType;
import com.surfira.notification.model.Channel;
import com.surfira.notification.core.SendResult;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.surfira.notification.TestData;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.NotificationContext;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SesEmailSenderTest {

  private final SesMailer mailer = mock(SesMailer.class);
  private final SesEmailSender sender = new SesEmailSender(TestData.email(true),
      new EmailTemplateRenderer(TestData.email(true), TestData.worker(), TestData.contact()), mailer,
      new SesErrorClassifier(), TestData.metrics().metrics);

  private void sendStaffAlert(Booking booking) {
    sender.send(new NotificationContext(TestData.staffEmail(), booking, "staff@surfira.test", 1));
  }

  @Test
  void repliesToAStaffAlertGoToTheCustomer() {
    sendStaffAlert(TestData.booking());

    verify(mailer).send(any(), eq("asha@example.com"), any(), any());
  }

  @Test
  void staffAlertIsStillSentWhenTheCustomerHasNoEmail() {
    sendStaffAlert(new Booking(TestData.BOOKING_ID, "3-day-basic", "3 Day Basic Surfing Course", "Asha Rao",
        "+919876543210", null, LocalDate.of(2027, 1, 12), true, null));

    verify(mailer).send(any(), eq("staff@surfira.test"), any(), any());
  }

  private static Booking bookingWithEmail(String email) {
    return new Booking(TestData.BOOKING_ID, "3-day-basic", "3 Day Basic Surfing Course", "Asha Rao",
        "+919876543210", email, LocalDate.of(2027, 1, 12), true, null);
  }

  @ParameterizedTest
  @ValueSource(strings = {"asha.example.com", "asha@example", "asha rao@example.com", "asha@@example.com",
      "asha@exa mple.com", "\u0906\u0936\u093e@example.com", "asha@-example.com", "asha@example.com>"})
  void aMalformedCustomerEmailIsNotUsedForRepliesAndTheStaffEmailIsStillSent(String email) {
    sendStaffAlert(bookingWithEmail(email));

    verify(mailer).send(eq("staff@surfira.test"), eq("staff@surfira.test"), any(), any());
  }

  @ParameterizedTest
  @ValueSource(strings = {"asha@example.com", "asha.rao+surf@mail.example.co.in", "a_r-9@x.io"})
  void aUsableCustomerEmailIsUsedForReplies(String email) {
    sendStaffAlert(bookingWithEmail(email));

    verify(mailer).send(any(), eq(email), any(), any());
  }

  @Test
  void spacesAroundTheCustomerEmailAreRemoved() {
    sendStaffAlert(bookingWithEmail("  asha@example.com "));

    verify(mailer).send(any(), eq("asha@example.com"), any(), any());
  }

  @Test
  void aCustomerEmailIsNeverTheReplyAddressOfTheCustomersOwnEmail() {
    sender.send(new NotificationContext(TestData.customerEmail(), TestData.booking(), "asha@example.com", 1));

    verify(mailer).send(eq("asha@example.com"), eq("staff@surfira.test"), any(), any());
  }

  @Test
  void anOverlongAddressIsNotUsable() {
    assertThat(SesEmailSender.isUsableAddress("a".repeat(250) + "@x.io")).isFalse();
  }

  @Test
  void disabledEmailIsSkipped() {
    var off = new SesEmailSender(TestData.email(false),
        new EmailTemplateRenderer(TestData.email(false), TestData.worker(), TestData.contact()), mailer,
        new SesErrorClassifier(), TestData.metrics().metrics);

    assertThat(off.send(new NotificationContext(TestData.customerEmail(), TestData.booking(), "asha@example.com", 1)))
        .isEqualTo(new SendResult.Skipped("Email is switched off"));
    verifyNoInteractions(mailer);
  }

  @Test
  void returnsTheSesMessageId() {
    when(mailer.send(any(), any(), any(), any())).thenReturn("ses-1");

    assertThat(sender.send(new NotificationContext(TestData.customerEmail(), TestData.booking(), "asha@example.com", 1)))
        .isEqualTo(new SendResult.Sent("ses-1"));
  }

  @Test
  void sesErrorIsClassified() {
    when(mailer.send(any(), any(), any(), any()))
        .thenThrow(MessageRejectedException.builder().message("suppressed").build());

    assertThat(sender.send(new NotificationContext(TestData.customerEmail(), TestData.booking(), "asha@example.com", 1)))
        .isEqualTo(new SendResult.PermanentFailure("MessageRejectedException", "suppressed"));
  }

  @Test
  void unknownTemplateIsPermanentAndNothingIsSent() {
    var msg = TestData.message(Channel.EMAIL, RecipientType.CUSTOMER, "CUSTOMER", "customer", "no-such-template");

    SendResult result = sender.send(new NotificationContext(msg, TestData.booking(), "asha@example.com", 1));

    assertThat(result).isInstanceOf(SendResult.PermanentFailure.class);
    assertThat(((SendResult.PermanentFailure) result).code()).isEqualTo("UNKNOWN_TEMPLATE");
    verifyNoInteractions(mailer);
  }
}
