package com.surfira.booking;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One notification to send. Its fields are exactly the SQS message the notification worker reads,
 * so names and values must match the worker's {@code NotificationMessage}.
 */
public record Notification(
    String notificationId,
    String bookingId,
    String channel,
    String recipientType,
    String recipientKey,
    String template) {

  /** Keys of {@code surfira.staff-whatsapp} in the worker's application.yml. */
  static final List<String> STAFF_WHATSAPP = List.of("surfira", "karthik");

  /** Every notification for a booking. The customer gets a WhatsApp message only if they agreed to it. */
  static List<Notification> forBooking(String bookingId, boolean whatsappConsent) {
    List<Notification> all = new ArrayList<>();
    all.add(of(bookingId, "EMAIL", "CUSTOMER", "customer", "CUSTOMER", "customer-ack"));
    all.add(of(bookingId, "EMAIL", "STAFF", "staff-inbox", "STAFF_INBOX", "staff-alert"));
    for (String key : STAFF_WHATSAPP) {
      all.add(of(bookingId, "WHATSAPP", "STAFF", key, "STAFF_" + key.toUpperCase(Locale.ROOT),
          "booking_alert_staff"));
    }
    if (whatsappConsent) {
      all.add(of(bookingId, "WHATSAPP", "CUSTOMER", "customer", "CUSTOMER", "booking_received_customer"));
    }
    return List.copyOf(all);
  }

  private static Notification of(String bookingId, String channel, String type, String key, String idSuffix,
      String template) {
    return new Notification(bookingId + "#" + channel + "#" + idSuffix, bookingId, channel, type, key, template);
  }

  /** Sort key in the bookings table, for example {@code NOTIF#EMAIL#CUSTOMER}. */
  String sortKey() {
    return "NOTIF#" + notificationId.substring(bookingId.length() + 1);
  }
}
