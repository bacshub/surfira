package com.surfira.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.TestData;
import com.surfira.notification.model.NotificationStatus;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.localstack.LocalStackContainer;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;

/**
 * Conditional updates against real DynamoDB (LocalStack). Needs Docker; skipped when Docker is
 * not available.
 */
@Testcontainers(disabledWithoutDocker = true)
class DynamoDbNotificationRepositoryIT {

  @Container
  static final LocalStackContainer LOCALSTACK = new LocalStackContainer("localstack/localstack:4").withServices("dynamodb");

  private static DynamoDbClient dynamoDb;
  private static DynamoDbNotificationRepository repository;

  private static final String ID = TestData.BOOKING_ID;
  private static final String NOTIF = ID + "#WHATSAPP#STAFF_KARTHIK";
  private static final Duration LEASE = Duration.ofSeconds(60);

  @BeforeAll
  static void createTable() {
    dynamoDb = DynamoDbClient.builder()
        .endpointOverride(LOCALSTACK.getEndpoint())
        .region(Region.of(LOCALSTACK.getRegion()))
        .credentialsProvider(StaticCredentialsProvider.create(
            AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
        .build();
    dynamoDb.createTable(r -> r.tableName("surfira-bookings")
        .billingMode(BillingMode.PAY_PER_REQUEST)
        .attributeDefinitions(
            a -> a.attributeName("pk").attributeType(ScalarAttributeType.S),
            a -> a.attributeName("sk").attributeType(ScalarAttributeType.S))
        .keySchema(
            k -> k.attributeName("pk").keyType(KeyType.HASH),
            k -> k.attributeName("sk").keyType(KeyType.RANGE)));
    repository = new DynamoDbNotificationRepository(dynamoDb, TestData.worker());
  }

  @BeforeEach
  void pendingNotification() {
    dynamoDb.putItem(r -> r.tableName("surfira-bookings").item(Map.of(
        "pk", AttributeValue.fromS("BOOKING#" + ID),
        "sk", AttributeValue.fromS("NOTIF#WHATSAPP#STAFF_KARTHIK"),
        "status", AttributeValue.fromS("PENDING"))));
  }

  private Map<String, AttributeValue> item() {
    return dynamoDb.getItem(r -> r.tableName("surfira-bookings").consistentRead(true)
        .key(TableKeys.notification(ID, NOTIF))).item();
  }

  @Test
  void fullRetryLifecycle() {
    Instant t0 = TestData.NOW;

    assertThat(repository.claim(ID, NOTIF, t0, LEASE)).isEqualTo(new ClaimResult.Claimed(1));
    assertThat(repository.claim(ID, NOTIF, t0.plusSeconds(1), LEASE)).isEqualTo(new ClaimResult.Busy());

    repository.markRetry(ID, NOTIF, "WHATSAPP_130429", "Rate limit", t0.plusSeconds(2));
    assertThat(item().get("status").s()).isEqualTo("PENDING");
    assertThat(item()).doesNotContainKey("leaseUntil");

    assertThat(repository.claim(ID, NOTIF, t0.plusSeconds(7), LEASE)).isEqualTo(new ClaimResult.Claimed(2));
    repository.markSent(ID, NOTIF, "wamid.1", t0.plusSeconds(8));
    assertThat(item().get("status").s()).isEqualTo("SENT");
    assertThat(item().get("providerMessageId").s()).isEqualTo("wamid.1");

    assertThat(repository.claim(ID, NOTIF, t0.plusSeconds(9), LEASE))
        .isEqualTo(new ClaimResult.AlreadyDone(NotificationStatus.SENT));
  }

  @Test
  void expiredLeaseCanBeClaimedAgain() {
    Instant t0 = TestData.NOW;
    repository.claim(ID, NOTIF, t0, LEASE);

    assertThat(repository.claim(ID, NOTIF, t0.plusSeconds(61), LEASE)).isEqualTo(new ClaimResult.Claimed(2));
  }

  @Test
  void markFailedAndAlertOnlyOnce() {
    repository.claim(ID, NOTIF, TestData.NOW, LEASE);
    repository.markFailed(ID, NOTIF, "WHATSAPP_131026", "x".repeat(800), TestData.NOW);

    assertThat(item().get("status").s()).isEqualTo("FAILED");
    assertThat(item().get("lastErrorMessage").s()).hasSize(500);
    assertThat(repository.markAlertSent(ID, NOTIF, TestData.NOW)).isTrue();
    assertThat(repository.markAlertSent(ID, NOTIF, TestData.NOW)).isFalse();
  }

  @Test
  void missingRecordIsNotFoundAndNeverCreated() {
    String missing = ID + "#EMAIL#CUSTOMER";

    assertThat(repository.claim(ID, missing, TestData.NOW, LEASE)).isEqualTo(new ClaimResult.NotFound());
    assertThat(repository.markAlertSent(ID, missing, TestData.NOW)).isFalse();
  }

  @Test
  void onlyOneOfTwoConcurrentClaimsWins() throws Exception {
    Callable<ClaimResult> claim = () -> repository.claim(ID, NOTIF, TestData.NOW, LEASE);
    try (var pool = Executors.newFixedThreadPool(2)) {
      List<ClaimResult> results = pool.invokeAll(List.of(claim, claim)).stream().map(f -> {
        try {
          return f.get();
        } catch (Exception e) {
          throw new IllegalStateException(e);
        }
      }).toList();

      assertThat(results).filteredOn(r -> r instanceof ClaimResult.Claimed).hasSize(1);
      assertThat(results).filteredOn(r -> r instanceof ClaimResult.Busy).hasSize(1);
    }
  }

  @Test
  void skippedIsFinal() {
    repository.claim(ID, NOTIF, TestData.NOW, LEASE);
    repository.markSkipped(ID, NOTIF, "WhatsApp is switched off", TestData.NOW);

    assertThat(item().get("status").s()).isEqualTo("SKIPPED");
    assertThat(item()).doesNotContainKey("leaseUntil");
    assertThat(repository.claim(ID, NOTIF, TestData.NOW.plusSeconds(1), LEASE))
        .isEqualTo(new ClaimResult.AlreadyDone(NotificationStatus.SKIPPED));
  }
}
