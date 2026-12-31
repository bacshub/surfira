package com.surfira.booking;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.Put;
import software.amazon.awssdk.services.dynamodb.model.ReturnValuesOnConditionCheckFailure;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItem;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;

/**
 * Saves a booking and its PENDING notification records together, in the layout the notification
 * worker reads: partition key {@code BOOKING#<id>}, sort key {@code META} or {@code NOTIF#...}.
 */
public class BookingStore {

  private final DynamoDbClient dynamoDb;
  private final String tableName;

  public BookingStore(DynamoDbClient dynamoDb, String tableName) {
    this.dynamoDb = dynamoDb;
    this.tableName = tableName;
  }

  /**
   * Saves the booking, unless this request was already saved by an earlier try.
   *
   * @return the notifications to queue: those of the saved booking
   */
  public List<Notification> save(Booking booking) {
    List<Notification> notifications = Notification.forBooking(booking.bookingId(), booking.whatsappConsent());
    List<TransactWriteItem> writes = new ArrayList<>();
    writes.add(put(bookingItem(booking)));
    notifications.forEach(n -> writes.add(put(notificationItem(n, booking))));
    try {
      dynamoDb.transactWriteItems(r -> r.transactItems(writes));
      return notifications;
    } catch (TransactionCanceledException e) {
      Map<String, AttributeValue> saved = alreadySaved(e);
      if (saved == null || !booking.requestId().equals(string(saved.get("requestId")))) {
        throw e;
      }
      AttributeValue consent = saved.get("whatsappConsent");
      return Notification.forBooking(booking.bookingId(), consent != null && Boolean.TRUE.equals(consent.bool()));
    }
  }

  /** The booking saved earlier under the same ID, or null if the transaction failed for another reason. */
  private static Map<String, AttributeValue> alreadySaved(TransactionCanceledException e) {
    if (!e.hasCancellationReasons() || e.cancellationReasons().isEmpty()) {
      return null;
    }
    CancellationReason booking = e.cancellationReasons().get(0);
    return "ConditionalCheckFailed".equals(booking.code()) && booking.hasItem() ? booking.item() : null;
  }

  private TransactWriteItem put(Map<String, AttributeValue> item) {
    return TransactWriteItem.builder().put(Put.builder()
        .tableName(tableName)
        .item(item)
        .conditionExpression("attribute_not_exists(pk)")
        .returnValuesOnConditionCheckFailure(ReturnValuesOnConditionCheckFailure.ALL_OLD)
        .build()).build();
  }

  private static Map<String, AttributeValue> bookingItem(Booking b) {
    Map<String, AttributeValue> item = new LinkedHashMap<>();
    item.put("pk", s("BOOKING#" + b.bookingId()));
    item.put("sk", s("META"));
    item.put("bookingId", s(b.bookingId()));
    item.put("requestId", s(b.requestId()));
    item.put("course", s(b.course()));
    item.put("courseName", s(b.courseName()));
    item.put("name", s(b.name()));
    item.put("phone", s(b.phoneE164()));
    item.put("email", s(b.email()));
    item.put("date", s(b.date().toString()));
    item.put("whatsappConsent", AttributeValue.fromBool(b.whatsappConsent()));
    item.put("createdAt", s(b.createdAt().toString()));
    return item;
  }

  private static Map<String, AttributeValue> notificationItem(Notification n, Booking b) {
    Map<String, AttributeValue> item = new LinkedHashMap<>();
    item.put("pk", s("BOOKING#" + n.bookingId()));
    item.put("sk", s(n.sortKey()));
    item.put("status", s("PENDING"));
    item.put("channel", s(n.channel()));
    item.put("recipientKey", s(n.recipientKey()));
    item.put("template", s(n.template()));
    item.put("createdAt", s(b.createdAt().toString()));
    return item;
  }

  private static AttributeValue s(String value) {
    return AttributeValue.fromS(value);
  }

  private static String string(AttributeValue value) {
    return value == null ? null : value.s();
  }
}
