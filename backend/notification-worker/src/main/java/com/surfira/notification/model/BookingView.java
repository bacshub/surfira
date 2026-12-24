package com.surfira.notification.model;

import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Booking fields formatted for people to read, shared by email templates and WhatsApp
 * template parameters. Example date: {@code Tue, 12 Jan 2027}; example phone: {@code +91 98765 43210}.
 */
public record BookingView(
    String bookingId,
    String courseName,
    String date,
    String customerName,
    String phone,
    String email) {

  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE, d MMM yyyy", Locale.ENGLISH);

  public static BookingView of(Booking booking) {
    return new BookingView(
        booking.bookingId(),
        booking.courseName(),
        booking.date() == null ? "" : DATE.format(booking.date()),
        booking.customerName(),
        formatPhone(booking.phoneE164()),
        booking.email());
  }

  /** Formats an Indian mobile number as {@code +91 98765 43210}; other numbers are returned unchanged. */
  static String formatPhone(String e164) {
    if (e164 != null && e164.matches("\\+91\\d{10}")) {
      return "+91 " + e164.substring(3, 8) + " " + e164.substring(8);
    }
    return e164;
  }
}
