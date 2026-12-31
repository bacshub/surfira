package com.surfira.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class BookingValidatorTest {

  static final String REQUEST_ID = "3f0c2a54-1b7e-4c55-9a63-0d9d6a1f7b21";
  /** 00:30 on 11 January in Goa, but still 10 January in UTC. */
  static final Clock CLOCK = Clock.fixed(Instant.parse("2027-01-10T19:00:00Z"), ZoneOffset.UTC);

  private final BookingValidator validator = new BookingValidator(CLOCK);

  static BookingRequest request(String name, String phone, String email, String date) {
    return new BookingRequest(REQUEST_ID, "3-day-basic", name, phone, email, date, true, "");
  }

  private InvalidBookingException rejected(BookingRequest request) {
    return catchThrowableOfType(InvalidBookingException.class, () -> validator.validate(request));
  }

  @Test
  void acceptsAValidBooking() {
    Booking b = validator.validate(request(" Asha\nRao ", "98765 43210", "asha@example.com", "2027-01-12"));

    assertThat(b.bookingId()).matches("BK-20270112-[2-9A-HJKMNP-TV-Z]{8}");
    assertThat(b.name()).isEqualTo("Asha Rao");
    assertThat(b.phoneE164()).isEqualTo("+919876543210");
    assertThat(b.courseName()).isEqualTo("3 Day Basic Surfing Course");
    assertThat(b.date()).isEqualTo(LocalDate.of(2027, 1, 12));
    assertThat(b.whatsappConsent()).isTrue();
  }

  @Test
  void theSameRequestAlwaysGetsTheSameId() {
    var request = request("Asha", "9876543210", "asha@example.com", "2027-01-12");
    assertThat(validator.validate(request).bookingId()).isEqualTo(validator.validate(request).bookingId());
  }

  @Test
  void consentIsOffUnlessGiven() {
    var r = new BookingRequest(REQUEST_ID, "1-day-intro", "Asha", "9876543210", "a@example.com", "2027-01-12", null, null);
    assertThat(validator.validate(r).whatsappConsent()).isFalse();
  }

  @Test
  void namesEveryWrongField() {
    var error = rejected(new BookingRequest(null, "kite", " ", "123", "asha", "soon", null, null));
    assertThat(error.errors()).containsOnlyKeys("requestId", "course", "name", "phone", "email", "date");
  }

  @ParameterizedTest
  @CsvSource({
      "+91 98765 43210, +919876543210", "098765-43210, +919876543210", "919876543210, +919876543210",
      "0044 7911 123456, +447911123456", "+1 (415) 555-0132, +14155550132"})
  void normalisesPhoneNumbers(String typed, String expected) {
    assertThat(BookingValidator.e164(typed)).isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "12345678", "+91 98765", "+9198765432101", "call me", "+0123456789"})
  void rejectsOtherPhoneNumbers(String typed) {
    assertThat(BookingValidator.e164(typed)).isNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"2027-01-10", "2028-01-12", "2027-02-30", "12/01/2027"})
  void rejectsDatesOutsideTheNextYear(String date) {
    assertThat(rejected(request("Asha", "9876543210", "asha@example.com", date)).errors()).containsOnlyKeys("date");
  }

  @Test
  void todayInGoaCanBeBooked() {
    assertThat(validator.validate(request("Asha", "9876543210", "asha@example.com", "2027-01-11"))).isNotNull();
  }

  @ParameterizedTest
  @ValueSource(strings = {"Win at https://spam.example", "WWW.spam.example", "a@spam.example"})
  void rejectsLinksInTheName(String name) {
    assertThat(rejected(request(name, "9876543210", "asha@example.com", "2027-01-12")).errors()).containsOnlyKeys("name");
  }

  @ParameterizedTest
  @ValueSource(strings = {"asha@", "asha@example", "a b@example.com", "asha@-example.com", "a..b@example.com",
      "asha@example.com,bob@example.com"})
  void rejectsMalformedEmails(String email) {
    assertThat(rejected(request("Asha", "9876543210", email, "2027-01-12")).errors()).containsOnlyKeys("email");
  }
}
