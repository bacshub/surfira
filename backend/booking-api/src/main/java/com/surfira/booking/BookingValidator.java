package com.surfira.booking;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Checks a booking request and turns it into a {@link Booking}, with the phone number in E.164 form. */
public class BookingValidator {

  /** Course names by slug. Keep in step with {@code courses} in {@code src/data/site.js}. */
  static final Map<String, String> COURSES = Map.of(
      "1-day-intro", "1 Day Surfing Course",
      "3-day-basic", "3 Day Basic Surfing Course",
      "5-day-basic", "5 Day Basic Surfing Course",
      "7-day-intermediate", "7 Day Intermediate Surfing Course");

  static final ZoneId BEACH = ZoneId.of("Asia/Kolkata");
  static final int MAX_NAME = 100;
  private static final int MAX_EMAIL = 254;

  private static final Pattern UUID =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final Pattern EMAIL =
      Pattern.compile("[A-Za-z0-9._%+'-]{1,64}@(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,}");
  private static final Pattern E164 = Pattern.compile("\\+[1-9]\\d{7,14}");
  /** The name is repeated in emails, so it must not be able to carry a link. */
  private static final Pattern LINK = Pattern.compile("://|www\\.|@", Pattern.CASE_INSENSITIVE);

  private final Clock clock;

  public BookingValidator(Clock clock) {
    this.clock = clock;
  }

  /** @throws InvalidBookingException naming every field that needs correcting */
  public Booking validate(BookingRequest r) {
    Map<String, String> errors = new LinkedHashMap<>();

    String requestId = text(r.requestId()).toLowerCase(Locale.ROOT);
    if (!UUID.matcher(requestId).matches()) {
      errors.put("requestId", "Please reload the page and try again.");
    }
    String course = text(r.course());
    if (!COURSES.containsKey(course)) {
      errors.put("course", "Choose a course.");
    }
    String name = text(r.name());
    if (name.isEmpty() || name.length() > MAX_NAME || LINK.matcher(name).find()) {
      errors.put("name", "Enter your name.");
    }
    String phone = e164(text(r.phone()));
    if (phone == null) {
      errors.put("phone", "Enter a valid phone number, with the country code if it isn't Indian.");
    }
    String email = text(r.email());
    if (email.length() > MAX_EMAIL || !EMAIL.matcher(email).matches() || email.contains("..")) {
      errors.put("email", "Enter a valid email address.");
    }
    LocalDate date = date(text(r.date()));
    LocalDate today = LocalDate.now(clock.withZone(BEACH));
    if (date == null || date.isBefore(today) || date.isAfter(today.plusYears(1))) {
      errors.put("date", "Choose a date from today up to one year ahead.");
    }

    if (!errors.isEmpty()) {
      throw new InvalidBookingException(errors);
    }
    return new Booking(BookingIds.of(date, requestId), requestId, course, COURSES.get(course), name, phone, email,
        date, Boolean.TRUE.equals(r.whatsappConsent()), clock.instant());
  }

  /** Trimmed, with line breaks and other control characters turned into spaces. */
  private static String text(String value) {
    return value == null ? "" : value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").strip();
  }

  /** E.164 number, or null if it isn't one. A number without a country code is taken as an Indian mobile. */
  static String e164(String value) {
    String number = value.replaceAll("[\\s().-]", "");
    if (number.startsWith("00")) {
      number = "+" + number.substring(2);
    } else if (number.matches("0?[6-9]\\d{9}")) {
      number = "+91" + number.substring(number.length() - 10);
    } else if (number.matches("91[6-9]\\d{9}")) {
      number = "+" + number;
    }
    if (number.startsWith("+91") && !number.matches("\\+91\\d{10}")) {
      return null;
    }
    return E164.matcher(number).matches() ? number : null;
  }

  private static LocalDate date(String value) {
    try {
      return LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }
}
