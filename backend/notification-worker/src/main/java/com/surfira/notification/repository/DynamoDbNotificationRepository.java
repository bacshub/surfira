package com.surfira.notification.repository;

import static com.surfira.notification.repository.TableKeys.n;
import static com.surfira.notification.repository.TableKeys.s;

import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.model.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.ReturnValue;
import software.amazon.awssdk.services.dynamodb.model.ReturnValuesOnConditionCheckFailure;

/**
 * Notification records in DynamoDB, changed only by conditional updates. {@code leaseUntil} is
 * stored as epoch milliseconds so it can be compared in a condition; other times are ISO strings.
 */
@Repository
public class DynamoDbNotificationRepository implements NotificationRepository {

  private static final Logger log = LoggerFactory.getLogger(DynamoDbNotificationRepository.class);
  static final int MAX_ERROR_MESSAGE = 500;

  private static final Map<String, String> STATUS_NAME = Map.of("#status", "status");
  private static final Set<String> FINAL = Set.of(
      NotificationStatus.SENT.name(), NotificationStatus.FAILED.name(), NotificationStatus.SKIPPED.name());

  private final DynamoDbClient dynamoDb;
  private final String tableName;

  public DynamoDbNotificationRepository(DynamoDbClient dynamoDb, WorkerProperties props) {
    this.dynamoDb = dynamoDb;
    this.tableName = props.tableName();
  }

  @Override
  public ClaimResult claim(String bookingId, String notificationId, Instant now, Duration lease) {
    try {
      var response = dynamoDb.updateItem(r -> r
          .tableName(tableName)
          .key(TableKeys.notification(bookingId, notificationId))
          .updateExpression("SET #status = :sending, leaseUntil = :leaseUntil, updatedAt = :now ADD attempts :one")
          .conditionExpression("#status = :pending OR (#status = :sending AND leaseUntil < :nowMs)")
          .expressionAttributeNames(STATUS_NAME)
          .expressionAttributeValues(Map.of(
              ":sending", s(NotificationStatus.SENDING.name()),
              ":pending", s(NotificationStatus.PENDING.name()),
              ":leaseUntil", n(now.plus(lease).toEpochMilli()),
              ":nowMs", n(now.toEpochMilli()),
              ":now", s(now.toString()),
              ":one", n(1)))
          .returnValues(ReturnValue.ALL_NEW)
          .returnValuesOnConditionCheckFailure(ReturnValuesOnConditionCheckFailure.ALL_OLD));
      return new ClaimResult.Claimed(Integer.parseInt(response.attributes().get("attempts").n()));
    } catch (ConditionalCheckFailedException e) {
      if (!e.hasItem() || e.item().isEmpty()) {
        return new ClaimResult.NotFound();
      }
      Map<String, AttributeValue> item = e.item();
      // Null when missing or not text (FINAL.contains(null) would throw).
      String status = item.containsKey("status") ? item.get("status").s() : null;
      if (NotificationStatus.FAILED.name().equals(status) && !item.containsKey("alertSentAt")) {
        return new ClaimResult.AlertPending(
            item.containsKey("attempts") ? Integer.parseInt(item.get("attempts").n()) : 0,
            item.containsKey("lastErrorCode") ? item.get("lastErrorCode").s() : "UNKNOWN",
            item.containsKey("lastErrorMessage") ? item.get("lastErrorMessage").s() : "");
      }
      if (status != null && FINAL.contains(status)) {
        return new ClaimResult.AlreadyDone(NotificationStatus.valueOf(status));
      }
      AttributeValue leaseUntil = item.get("leaseUntil");
      boolean sending = NotificationStatus.SENDING.name().equals(status);
      if (sending && leaseUntil != null && leaseUntil.n() != null) {
        return new ClaimResult.Busy();
      }
      // Anything else would be refused on every delivery, so it must not be treated as busy.
      if (sending) {
        return new ClaimResult.Unusable("status SENDING without a lease");
      }
      return new ClaimResult.Unusable(status == null ? "no status" : "status " + status);
    }
  }

  @Override
  public void markSent(String bookingId, String notificationId, String providerMessageId, Instant now) {
    updateWhileSending(bookingId, notificationId,
        "SET #status = :sent, providerMessageId = :id, sentAt = :now, updatedAt = :now REMOVE leaseUntil",
        Map.of(":sent", s(NotificationStatus.SENT.name()), ":id", s(providerMessageId), ":now", s(now.toString())));
  }

  @Override
  public void markSkipped(String bookingId, String notificationId, String reason, Instant now) {
    updateWhileSending(bookingId, notificationId,
        "SET #status = :skipped, skipReason = :reason, updatedAt = :now REMOVE leaseUntil",
        Map.of(":skipped", s(NotificationStatus.SKIPPED.name()), ":reason", s(reason), ":now", s(now.toString())));
  }

  @Override
  public void markRetry(String bookingId, String notificationId, String code, String message, Instant now) {
    updateWhileSending(bookingId, notificationId,
        "SET #status = :pending, lastErrorCode = :code, lastErrorMessage = :msg, updatedAt = :now REMOVE leaseUntil",
        Map.of(":pending", s(NotificationStatus.PENDING.name()), ":code", s(code), ":msg", s(truncate(message)),
            ":now", s(now.toString())));
  }

  @Override
  public void markFailed(String bookingId, String notificationId, String code, String message, Instant now) {
    updateWhileSending(bookingId, notificationId,
        "SET #status = :failed, lastErrorCode = :code, lastErrorMessage = :msg, updatedAt = :now REMOVE leaseUntil",
        Map.of(":failed", s(NotificationStatus.FAILED.name()), ":code", s(code), ":msg", s(truncate(message)),
            ":now", s(now.toString())));
  }

  @Override
  public boolean markAlertSent(String bookingId, String notificationId, Instant now) {
    try {
      dynamoDb.updateItem(r -> r
          .tableName(tableName)
          .key(TableKeys.notification(bookingId, notificationId))
          .updateExpression("SET alertSentAt = :now")
          .conditionExpression("attribute_exists(pk) AND attribute_not_exists(alertSentAt)")
          .expressionAttributeValues(Map.of(":now", s(now.toString()))));
      return true;
    } catch (ConditionalCheckFailedException e) {
      return false;
    }
  }

  private void updateWhileSending(String bookingId, String notificationId, String update, Map<String, AttributeValue> values) {
    Map<String, AttributeValue> all = new HashMap<>(values);
    all.put(":sending", s(NotificationStatus.SENDING.name()));
    try {
      dynamoDb.updateItem(r -> r
          .tableName(tableName)
          .key(TableKeys.notification(bookingId, notificationId))
          .updateExpression(update)
          .conditionExpression("#status = :sending")
          .expressionAttributeNames(STATUS_NAME)
          .expressionAttributeValues(all));
    } catch (ConditionalCheckFailedException e) {
      log.warn("Notification {} is no longer SENDING; another invocation took over after the lease expired", notificationId);
    }
  }

  static String truncate(String message) {
    if (message == null) {
      return "";
    }
    return message.length() <= MAX_ERROR_MESSAGE ? message : message.substring(0, MAX_ERROR_MESSAGE);
  }
}
