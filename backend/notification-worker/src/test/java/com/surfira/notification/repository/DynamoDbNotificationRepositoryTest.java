package com.surfira.notification.repository;

import software.amazon.awssdk.services.dynamodb.model.UpdateItemResponse;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import java.util.List;
import java.util.ArrayList;
import static com.surfira.notification.repository.TableKeys.n;
import static com.surfira.notification.repository.TableKeys.s;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import com.surfira.notification.model.NotificationStatus;
import java.time.Duration;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;

/** How a refused claim is read. The conditions themselves are tested in DynamoDbNotificationRepositoryIT. */
class DynamoDbNotificationRepositoryTest {

  private final DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
  private final DynamoDbNotificationRepository repository =
      new DynamoDbNotificationRepository(dynamoDb, TestData.worker());

  @SuppressWarnings("unchecked")
  private ClaimResult claimRefusedWith(Map<String, AttributeValue> item) {
    when(dynamoDb.updateItem(any(Consumer.class)))
        .thenThrow(ConditionalCheckFailedException.builder().item(item).build());
    return repository.claim(TestData.BOOKING_ID, TestData.BOOKING_ID + "#EMAIL#CUSTOMER", TestData.NOW,
        Duration.ofSeconds(60));
  }

  @Test
  void failedWithoutAnAlertIsAlertPending() {
    assertThat(claimRefusedWith(Map.of("status", s("FAILED"), "attempts", n(4), "lastErrorCode", s("X"),
        "lastErrorMessage", s("down")))).isEqualTo(new ClaimResult.AlertPending(4, "X", "down"));
  }

  @Test
  void failedAndAlertedIsAlreadyDone() {
    assertThat(claimRefusedWith(Map.of("status", s("FAILED"), "alertSentAt", s("2027-01-10T04:11:07Z"))))
        .isEqualTo(new ClaimResult.AlreadyDone(NotificationStatus.FAILED));
  }

  @Test
  void sentIsAlreadyDone() {
    assertThat(claimRefusedWith(Map.of("status", s("SENT"))))
        .isEqualTo(new ClaimResult.AlreadyDone(NotificationStatus.SENT));
  }

  @Test
  void sendingWithALiveLeaseIsBusy() {
    assertThat(claimRefusedWith(Map.of("status", s("SENDING"), "leaseUntil", n(TestData.NOW.toEpochMilli() + 30_000))))
        .isEqualTo(new ClaimResult.Busy());
  }

  @Test
  void noRecordIsNotFound() {
    assertThat(claimRefusedWith(Map.of())).isEqualTo(new ClaimResult.NotFound());
  }

  @Test
  void recordWithoutAStatusIsUnusable() {
    assertThat(claimRefusedWith(Map.of("attempts", n(1))))
        .isEqualTo(new ClaimResult.Unusable("no status"));
  }

  @Test
  void statusThatIsNotTextIsUnusable() {
    assertThat(claimRefusedWith(Map.of("status", n(1))))
        .isEqualTo(new ClaimResult.Unusable("no status"));
  }

  @Test
  void unknownStatusIsUnusable() {
    assertThat(claimRefusedWith(Map.of("status", s("PROCESSING"))))
        .isEqualTo(new ClaimResult.Unusable("status PROCESSING"));
  }

  @Test
  void sendingWithoutALeaseIsUnusable() {
    assertThat(claimRefusedWith(Map.of("status", s("SENDING"))))
        .isEqualTo(new ClaimResult.Unusable("status SENDING without a lease"));
  }

  @Test
  void sendingWithALeaseThatIsNotANumberIsUnusable() {
    assertThat(claimRefusedWith(Map.of("status", s("SENDING"), "leaseUntil", s("2027-01-10T04:11:07Z"))))
        .isEqualTo(new ClaimResult.Unusable("status SENDING without a lease"));
  }

  @Test
  void claimTakesTheLeaseAndReturnsTheAttemptNumber() {
    var requests = recordRequests(UpdateItemResponse.builder().attributes(Map.of("attempts", n(2))).build());

    var result = repository.claim(TestData.BOOKING_ID, NOTIFICATION, TestData.NOW, Duration.ofSeconds(60));

    assertThat(result).isEqualTo(new ClaimResult.Claimed(2));
    UpdateItemRequest request = requests.getFirst();
    assertThat(request.tableName()).isEqualTo("surfira-bookings");
    assertThat(request.key()).isEqualTo(TableKeys.notification(TestData.BOOKING_ID, NOTIFICATION));
    assertThat(request.conditionExpression()).isEqualTo("#status = :pending OR (#status = :sending AND leaseUntil < :nowMs)");
    assertThat(request.expressionAttributeValues().get(":leaseUntil"))
        .isEqualTo(n(TestData.NOW.plusSeconds(60).toEpochMilli()));
    assertThat(request.expressionAttributeValues().get(":nowMs")).isEqualTo(n(TestData.NOW.toEpochMilli()));
  }

  @Test
  void outcomesAreRecordedOnlyWhileThisRunHoldsTheLease() {
    var requests = recordRequests(UpdateItemResponse.builder().build());

    repository.markSent(TestData.BOOKING_ID, NOTIFICATION, "ses-1", TestData.NOW);
    repository.markRetry(TestData.BOOKING_ID, NOTIFICATION, "X", "down", TestData.NOW);
    repository.markFailed(TestData.BOOKING_ID, NOTIFICATION, "X", "down", TestData.NOW);

    assertThat(requests).hasSize(3).allSatisfy(r -> {
      assertThat(r.conditionExpression()).isEqualTo("#status = :sending");
      assertThat(r.updateExpression()).contains("REMOVE leaseUntil");
    });
    assertThat(requests.get(0).expressionAttributeValues().get(":sent")).isEqualTo(s("SENT"));
    assertThat(requests.get(1).expressionAttributeValues().get(":pending")).isEqualTo(s("PENDING"));
    assertThat(requests.get(2).expressionAttributeValues().get(":failed")).isEqualTo(s("FAILED"));
  }

  @Test
  @SuppressWarnings("unchecked")
  void outcomeAfterAnotherRunTookOverIsOnlyLogged() {
    when(dynamoDb.updateItem(any(Consumer.class))).thenThrow(ConditionalCheckFailedException.builder().build());

    repository.markSent(TestData.BOOKING_ID, NOTIFICATION, "ses-1", TestData.NOW);  // does not throw
  }

  @Test
  void longErrorMessagesAreCutTo500Characters() {
    var requests = recordRequests(UpdateItemResponse.builder().build());

    repository.markFailed(TestData.BOOKING_ID, NOTIFICATION, "X", "e".repeat(800), TestData.NOW);

    assertThat(requests.getFirst().expressionAttributeValues().get(":msg").s()).hasSize(500);
    assertThat(DynamoDbNotificationRepository.truncate(null)).isEmpty();
  }

  @Test
  @SuppressWarnings("unchecked")
  void alertIsRecordedOnlyOnce() {
    when(dynamoDb.updateItem(any(Consumer.class)))
        .thenReturn(UpdateItemResponse.builder().build())
        .thenThrow(ConditionalCheckFailedException.builder().build());

    assertThat(repository.markAlertSent(TestData.BOOKING_ID, NOTIFICATION, TestData.NOW)).isTrue();
    assertThat(repository.markAlertSent(TestData.BOOKING_ID, NOTIFICATION, TestData.NOW)).isFalse();
  }

  private static final String NOTIFICATION = TestData.BOOKING_ID + "#EMAIL#CUSTOMER";

  /** Answers every update with {@code response} and keeps the requests the repository built. */
  @SuppressWarnings("unchecked")
  private List<UpdateItemRequest> recordRequests(UpdateItemResponse response) {
    List<UpdateItemRequest> requests = new ArrayList<>();
    when(dynamoDb.updateItem(any(Consumer.class))).thenAnswer(call -> {
      var builder = UpdateItemRequest.builder();
      ((Consumer<UpdateItemRequest.Builder>) call.getArgument(0)).accept(builder);
      requests.add(builder.build());
      return response;
    });
    return requests;
  }

  @Test
  void skippedIsAlreadyDone() {
    assertThat(claimRefusedWith(Map.of("status", s("SKIPPED"))))
        .isEqualTo(new ClaimResult.AlreadyDone(NotificationStatus.SKIPPED));
  }

  @Test
  void skippedIsRecordedOnlyWhileThisRunHoldsTheLease() {
    var requests = recordRequests(UpdateItemResponse.builder().build());

    repository.markSkipped(TestData.BOOKING_ID, NOTIFICATION, "Email is switched off", TestData.NOW);

    UpdateItemRequest request = requests.getFirst();
    assertThat(request.conditionExpression()).isEqualTo("#status = :sending");
    assertThat(request.expressionAttributeValues().get(":skipped")).isEqualTo(s("SKIPPED"));
    assertThat(request.expressionAttributeValues().get(":reason")).isEqualTo(s("Email is switched off"));
  }
}
