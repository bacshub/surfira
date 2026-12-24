package com.surfira.notification.model;

/**
 * Body of one SQS message: one notification to send. It carries no personal data; the worker
 * reads the booking from DynamoDB.
 *
 * @param notificationId for example {@code BK-20270112-7F3K#WHATSAPP#STAFF_KARTHIK}
 * @param recipientKey   {@code customer}, {@code staff-inbox}, or a staff WhatsApp key such as {@code karthik}
 * @param template       {@code customer-ack}, {@code staff-alert}, or a WhatsApp template name
 */
public record NotificationMessage(
    String notificationId,
    String bookingId,
    Channel channel,
    RecipientType recipientType,
    String recipientKey,
    String template) {

  /** The {@code recipientKey} of every customer notification. */
  public static final String CUSTOMER_KEY = "customer";

  /** True when every field is present and the notification ID belongs to the booking. */
  public boolean isComplete() {
    return notBlank(notificationId)
        && notBlank(bookingId)
        && channel != null
        && recipientType != null
        && notBlank(recipientKey)
        && notBlank(template)
        && notificationId.startsWith(bookingId + "#")
        && notificationId.length() > bookingId.length() + 1;
  }

  /**
   * True when {@code recipientType} and {@code recipientKey} agree: {@code CUSTOMER} always goes
   * with the key {@code customer}, and {@code STAFF} never does.
   */
  public boolean recipientMatches() {
    return (recipientType == RecipientType.CUSTOMER) == CUSTOMER_KEY.equals(recipientKey);
  }

  /** True if either field says customer, so the customer's consent is checked even when the two disagree. */
  public boolean isForCustomer() {
    return recipientType == RecipientType.CUSTOMER || CUSTOMER_KEY.equals(recipientKey);
  }

  private static boolean notBlank(String value) {
    return value != null && !value.isBlank();
  }
}
