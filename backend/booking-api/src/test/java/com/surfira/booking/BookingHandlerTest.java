package com.surfira.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.CancellationReason;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsRequest;
import software.amazon.awssdk.services.dynamodb.model.TransactWriteItemsResponse;
import software.amazon.awssdk.services.dynamodb.model.TransactionCanceledException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;
import tools.jackson.databind.json.JsonMapper;

/** The handler with real validation, storage and queueing, and mocked AWS clients. */
@SuppressWarnings("unchecked")
class BookingHandlerTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String BODY = """
      {"requestId":"%s","course":"3-day-basic","name":"Asha Rao","phone":"98765 43210",
       "email":"asha@example.com","date":"2027-01-12","whatsappConsent":%s,"website":"%s"}""";

  private final DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
  private final SqsClient sqs = mock(SqsClient.class);
  private final List<String> log = new ArrayList<>();
  private final List<TransactWriteItemsRequest> writes = new ArrayList<>();
  private final List<SendMessageBatchRequest> batches = new ArrayList<>();
  private BookingHandler handler;

  @BeforeEach
  void setUp() {
    when(dynamoDb.transactWriteItems(any(Consumer.class))).thenAnswer(call -> {
      var builder = TransactWriteItemsRequest.builder();
      call.getArgument(0, Consumer.class).accept(builder);
      writes.add(builder.build());
      return TransactWriteItemsResponse.builder().build();
    });
    queueAnswers();
    handler = new BookingHandler(new BookingValidator(BookingValidatorTest.CLOCK),
        new BookingStore(dynamoDb, "surfira-bookings"), new NotificationQueue(sqs, "https://queue.test"), log::add);
  }

  /** SQS rejects message "1" in the first {@code failures} batches, and accepts everything after that. */
  private void queueAnswers(int... failures) {
    int failing = failures.length == 0 ? 0 : failures[0];
    batches.clear();
    when(sqs.sendMessageBatch(any(Consumer.class))).thenAnswer(call -> {
      var builder = SendMessageBatchRequest.builder();
      call.getArgument(0, Consumer.class).accept(builder);
      batches.add(builder.build());
      var response = SendMessageBatchResponse.builder();
      if (batches.size() <= failing) {
        response.failed(BatchResultErrorEntry.builder().id("1").code("InternalError").build());
      }
      return response.build();
    });
  }

  private APIGatewayV2HTTPResponse post(String body) {
    return handler.handleRequest(APIGatewayV2HTTPEvent.builder().withBody(body).build(), null);
  }

  private static String body(boolean consent, String website) {
    return BODY.formatted(BookingValidatorTest.REQUEST_ID, consent, website);
  }

  @Test
  void savesTheBookingAndQueuesEveryNotification() {
    var response = post(body(true, ""));

    assertThat(response.getStatusCode()).isEqualTo(201);
    String id = JSON.readTree(response.getBody()).get("bookingId").asString();
    var items = writes.get(0).transactItems().stream().map(w -> w.put().item()).toList();
    assertThat(items).extracting(i -> i.get("pk").s()).containsOnly("BOOKING#" + id);
    assertThat(items).extracting(i -> i.get("sk").s()).containsExactly("META", "NOTIF#EMAIL#CUSTOMER",
        "NOTIF#EMAIL#STAFF_INBOX", "NOTIF#WHATSAPP#STAFF_SURFIRA", "NOTIF#WHATSAPP#STAFF_KARTHIK",
        "NOTIF#WHATSAPP#CUSTOMER");
    assertThat(items.get(0)).containsEntry("phone", AttributeValue.fromS("+919876543210"))
        .containsEntry("course", AttributeValue.fromS("3-day-basic"))
        .containsEntry("date", AttributeValue.fromS("2027-01-12"))
        .containsEntry("whatsappConsent", AttributeValue.fromBool(true));
    assertThat(items.subList(1, 6)).allSatisfy(i -> assertThat(i.get("status").s()).isEqualTo("PENDING"));

    assertThat(batches).hasSize(1);
    var message = JSON.readTree(batches.get(0).entries().get(0).messageBody());
    assertThat(message.get("notificationId").asString()).isEqualTo(id + "#EMAIL#CUSTOMER");
    assertThat(message.get("bookingId").asString()).isEqualTo(id);
    assertThat(message.get("channel").asString()).isEqualTo("EMAIL");
    assertThat(message.get("recipientType").asString()).isEqualTo("CUSTOMER");
    assertThat(message.get("recipientKey").asString()).isEqualTo("customer");
    assertThat(message.get("template").asString()).isEqualTo("customer-ack");
    assertThat(batches.get(0).entries()).hasSize(5).allSatisfy(e ->
        assertThat(e.messageBody()).doesNotContain("Asha", "98765", "example.com"));
    assertThat(log).containsExactly("booking.received " + id);
  }

  @Test
  void sendsNoCustomerWhatsAppWithoutConsent() {
    post(body(false, ""));
    assertThat(batches.get(0).entries()).hasSize(4)
        .noneSatisfy(e -> assertThat(e.messageBody()).contains("booking_received_customer"));
  }

  @Test
  void aRepeatedRequestIsQueuedAgainAsItWasSaved() {
    var saved = Map.of("requestId", AttributeValue.fromS(BookingValidatorTest.REQUEST_ID),
        "whatsappConsent", AttributeValue.fromBool(false));
    when(dynamoDb.transactWriteItems(any(Consumer.class))).thenThrow(cancelled("ConditionalCheckFailed", saved));

    assertThat(post(body(true, "")).getStatusCode()).isEqualTo(201);
    assertThat(batches.get(0).entries()).hasSize(4);
  }

  @Test
  void anotherBookingWithTheSameIdIsNotTouched() {
    var other = Map.of("requestId", AttributeValue.fromS("another"));
    when(dynamoDb.transactWriteItems(any(Consumer.class))).thenThrow(cancelled("ConditionalCheckFailed", other));

    assertThat(post(body(true, "")).getStatusCode()).isEqualTo(503);
    verifyNoInteractions(sqs);
  }

  @Test
  void answers503WhenTheBookingCannotBeSaved() {
    when(dynamoDb.transactWriteItems(any(Consumer.class))).thenThrow(cancelled("ThrottlingError", Map.of()));

    assertThat(post(body(true, "")).getStatusCode()).isEqualTo(503);
    assertThat(log).singleElement().asString().startsWith("booking.error BK-20270112-");
  }

  @Test
  void queuesOnlyTheRejectedMessageAgain() {
    queueAnswers(1);
    assertThat(post(body(true, "")).getStatusCode()).isEqualTo(201);
    assertThat(batches).hasSize(2);
    assertThat(batches.get(1).entries()).singleElement().extracting("id").isEqualTo("1");
  }

  @Test
  void answers503WhenAMessageStaysRejected() {
    queueAnswers(2);
    assertThat(post(body(true, "")).getStatusCode()).isEqualTo(503);
  }

  @Test
  void ignoresBots() {
    assertThat(post(body(true, "https://spam.example")).getStatusCode()).isEqualTo(400);
    verifyNoInteractions(dynamoDb, sqs);
  }

  @Test
  void rejectsWhatItCannotRead() {
    assertThat(post(null).getStatusCode()).isEqualTo(400);
    assertThat(post("not json").getStatusCode()).isEqualTo(400);
    assertThat(post("null").getStatusCode()).isEqualTo(400);
    assertThat(post(" ".repeat(5_000)).getStatusCode()).isEqualTo(400);
    verifyNoInteractions(dynamoDb, sqs);
  }

  @Test
  void returnsAMessageForEachWrongField() {
    var response = post(body(true, "").replace("3-day-basic", "kite"));
    assertThat(response.getStatusCode()).isEqualTo(400);
    assertThat(JSON.readTree(response.getBody()).get("errors").get("course").asString()).isEqualTo("Choose a course.");
  }

  @Test
  void readsBase64Bodies() {
    String encoded = Base64.getEncoder().encodeToString(body(true, "").getBytes(StandardCharsets.UTF_8));
    var event = APIGatewayV2HTTPEvent.builder().withBody(encoded).withIsBase64Encoded(true).build();
    assertThat(handler.handleRequest(event, null).getStatusCode()).isEqualTo(201);
  }

  private static TransactionCanceledException cancelled(String code, Map<String, AttributeValue> item) {
    var reason = CancellationReason.builder().code(code);
    if (!item.isEmpty()) {
      reason.item(item);
    }
    return TransactionCanceledException.builder().message(code).cancellationReasons(reason.build()).build();
  }
}
