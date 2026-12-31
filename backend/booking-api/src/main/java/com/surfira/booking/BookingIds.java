package com.surfira.booking;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Booking IDs such as {@code BK-20270112-7F3KM2QX}: the course date, then 8 characters derived from
 * the request ID. The same request always gets the same ID, which is what stops double bookings.
 */
final class BookingIds {

  /** No 0/O, 1/I/L or U, so an ID can be read out over the phone. */
  private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
  private static final int LENGTH = 8;

  private BookingIds() {}

  static String of(LocalDate date, String requestId) {
    byte[] hash = sha256(requestId);
    var id = new StringBuilder("BK-").append(DateTimeFormatter.BASIC_ISO_DATE.format(date)).append('-');
    for (int i = 0; i < LENGTH; i++) {
      int pair = (hash[2 * i] & 0xff) << 8 | (hash[2 * i + 1] & 0xff);
      id.append(ALPHABET.charAt(pair % ALPHABET.length()));
    }
    return id.toString();
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);  // every Java runtime has SHA-256
    }
  }
}
