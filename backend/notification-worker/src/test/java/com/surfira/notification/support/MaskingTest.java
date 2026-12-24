package com.surfira.notification.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MaskingTest {

  @Test
  void phoneKeepsCountryCodeAndLastFourDigits() {
    assertThat(Masking.phone("+919632189321")).isEqualTo("+91******9321");
  }

  @Test
  void emailKeepsFirstAndLastCharacterOfTheLocalPart() {
    assertThat(Masking.email("staff@surfira.test")).isEqualTo("s***f@surfira.test");
    assertThat(Masking.email("ab@x.com")).isEqualTo("a*@x.com");
  }

  @Test
  void textMasksEveryEmailAddressAndPhoneNumberInIt() {
    assertThat(Masking.text("Email address is not verified: asha@example.com, reply-to staff@surfira.test"))
        .isEqualTo("Email address is not verified: a**a@example.com, reply-to s***f@surfira.test");
    assertThat(Masking.text("(#100) Invalid parameter: to=919876543210"))
        .isEqualTo("(#100) Invalid parameter: to=+91******3210");
    assertThat(Masking.text("Recipient +91 98765 43210 is not on WhatsApp"))
        .isEqualTo("Recipient +91******3210 is not on WhatsApp");
  }

  @Test
  void textKeepsBookingIdsErrorCodesAndAwsAccountIds() {
    String text = "(#131026) Message undeliverable for BK-20270112-7F3K; "
        + "arn:aws:ses:ap-south-1:123456789012:identity/surfira.test, request 4d2f1c9e-1234-5678-9abc-def012345678";

    assertThat(Masking.text(text)).isEqualTo(text);
    assertThat(Masking.text(null)).isNull();
  }

  @Test
  void recipientPicksEmailOrPhone() {
    assertThat(Masking.recipient("asha@example.com")).isEqualTo("a**a@example.com");
    assertThat(Masking.recipient("+919876543210")).isEqualTo("+91******3210");
    assertThat(Masking.recipient(null)).isNull();
  }
}
