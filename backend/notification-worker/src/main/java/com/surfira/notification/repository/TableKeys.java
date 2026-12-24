package com.surfira.notification.repository;

import java.util.Map;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * Keys of the {@code surfira-bookings} table. A booking and its notifications share the
 * partition key {@code BOOKING#<bookingId>}; the booking's sort key is {@code META}, a
 * notification's is {@code NOTIF#<channel>#<recipient>}.
 */
final class TableKeys {

  static final String PK = "pk";
  static final String SK = "sk";

  private TableKeys() {}

  static Map<String, AttributeValue> booking(String bookingId) {
    return Map.of(PK, s(pk(bookingId)), SK, s("META"));
  }

  /** Notification {@code BK-1#WHATSAPP#STAFF_KARTHIK} has sort key {@code NOTIF#WHATSAPP#STAFF_KARTHIK}. */
  static Map<String, AttributeValue> notification(String bookingId, String notificationId) {
    String prefix = bookingId + "#";
    if (!notificationId.startsWith(prefix) || notificationId.length() == prefix.length()) {
      throw new IllegalArgumentException("Notification " + notificationId + " does not belong to booking " + bookingId);
    }
    return Map.of(PK, s(pk(bookingId)), SK, s("NOTIF#" + notificationId.substring(prefix.length())));
  }

  private static String pk(String bookingId) {
    return "BOOKING#" + bookingId;
  }

  static AttributeValue s(String value) {
    return AttributeValue.fromS(value);
  }

  static AttributeValue n(long value) {
    return AttributeValue.fromN(Long.toString(value));
  }
}
