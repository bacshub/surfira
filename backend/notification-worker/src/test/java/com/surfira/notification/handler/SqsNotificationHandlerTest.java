package com.surfira.notification.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.surfira.notification.TestData;
import com.surfira.notification.core.NotificationProcessor;
import com.surfira.notification.core.ProcessOutcome;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationMessage;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;

class SqsNotificationHandlerTest {

  private static final String VALID_BODY = """
      {"notificationId":"BK-20270112-7F3K#WHATSAPP#STAFF_KARTHIK","bookingId":"BK-20270112-7F3K",
       "channel":"WHATSAPP","recipientType":"STAFF","recipientKey":"karthik","template":"booking_alert_staff"}""";
  private static final String QUEUE_ARN = "arn:aws:sqs:ap-south-1:123456789012:booking-notifications";

  private final NotificationProcessor processor = mock(NotificationProcessor.class);
  private final SqsClient sqs = mock(SqsClient.class);
  private final TestData.MetricsBuffer metrics = TestData.metrics();
  private final SqsNotificationHandler handler =
      new SqsNotificationHandler(processor, sqs, metrics.metrics);

  private static SQSEvent event(String body) {
    return event(body, QUEUE_ARN);
  }

  private static SQSEvent event(String body, String queueArn) {
    var message = new SQSEvent.SQSMessage();
    message.setMessageId("msg-1");
    message.setEventSourceArn(queueArn);
    message.setReceiptHandle("receipt-1");
    message.setBody(body);
    var event = new SQSEvent();
    event.setRecords(List.of(message));
    return event;
  }

  private static List<String> failedIds(SQSBatchResponse response) {
    return response.getBatchItemFailures().stream().map(SQSBatchResponse.BatchItemFailure::getItemIdentifier).toList();
  }

  @Test
  void readsTheMessageAndPassesItToTheProcessor() {
    when(processor.process(any())).thenReturn(ProcessOutcome.done());

    SQSBatchResponse response = handler.handle(event(VALID_BODY));

    var msg = ArgumentCaptor.forClass(NotificationMessage.class);
    verify(processor).process(msg.capture());
    assertThat(msg.getValue().channel()).isEqualTo(Channel.WHATSAPP);
    assertThat(msg.getValue().recipientKey()).isEqualTo("karthik");
    assertThat(failedIds(response)).isEmpty();
    verifyNoInteractions(sqs);
  }

  @Test
  void retryHidesTheMessageForTheBackoffDelayAndReportsIt() {
    when(processor.process(any())).thenReturn(ProcessOutcome.retryAfter(Duration.ofSeconds(10)));

    SQSBatchResponse response = handler.handle(event(VALID_BODY));

    var request = ArgumentCaptor.forClass(ChangeMessageVisibilityRequest.class);
    verify(sqs).changeMessageVisibility(request.capture());
    assertThat(request.getValue().visibilityTimeout()).isEqualTo(10);
    assertThat(request.getValue().receiptHandle()).isEqualTo("receipt-1");
    assertThat(request.getValue().queueUrl())
        .isEqualTo("https://sqs.ap-south-1.amazonaws.com/123456789012/booking-notifications");
    assertThat(failedIds(response)).containsExactly("msg-1");
  }

  @Test
  void retryWithoutAQueueArnIsStillReportedAndUsesTheDefaultWait() {
    when(processor.process(any())).thenReturn(ProcessOutcome.retryAfter(Duration.ofSeconds(10)));

    SQSBatchResponse response = handler.handle(event(VALID_BODY, null));

    assertThat(failedIds(response)).containsExactly("msg-1");
    verifyNoInteractions(sqs);
  }

  @Test
  void queueUrlIsBuiltFromTheQueueArn() {
    assertThat(SqsNotificationHandler.queueUrl("arn:aws:sqs:us-east-1:000000000000:orders.fifo"))
        .isEqualTo("https://sqs.us-east-1.amazonaws.com/000000000000/orders.fifo");
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"booking-notifications", "https://sqs.ap-south-1.amazonaws.com/123456789012/q",
      "arn:aws:sns:ap-south-1:123456789012:topic", "arn:aws:sqs:ap-south-1:123456789012:",
      "arn:aws:sqs:ap-south-1:12345:booking-notifications", "arn:aws:sqs:ap-south-1:123456789012:a/b"})
  void aValueThatIsNotAQueueArnGivesNoUrl(String value) {
    assertThat(SqsNotificationHandler.queueUrl(value)).isNull();
  }

  @Test
  void unexpectedErrorIsRetriedWithTheDefaultVisibilityTimeout() {
    when(processor.process(any())).thenThrow(new IllegalStateException("bug"));

    SQSBatchResponse response = handler.handle(event(VALID_BODY));

    assertThat(failedIds(response)).containsExactly("msg-1");
    verify(sqs, never()).changeMessageVisibility(any(ChangeMessageVisibilityRequest.class));
  }

  @Test
  void unreadableMessageIsKeptForTheDeadLetterQueue() {
    SQSBatchResponse response = handler.handle(event("not json"));

    assertThat(failedIds(response)).containsExactly("msg-1");
    var request = ArgumentCaptor.forClass(ChangeMessageVisibilityRequest.class);
    verify(sqs).changeMessageVisibility(request.capture());
    assertThat(request.getValue().visibilityTimeout()).isEqualTo(30);
    verifyNoInteractions(processor);
    assertThat(metrics.text()).contains("Unreadable");
  }

  @Test
  void messageWhoseIdDoesNotMatchItsBookingIsKeptForTheDeadLetterQueue() {
    String body = VALID_BODY.replace("\"bookingId\":\"BK-20270112-7F3K\"", "\"bookingId\":\"BK-OTHER\"");

    SQSBatchResponse response = handler.handle(event(body));

    assertThat(failedIds(response)).containsExactly("msg-1");
    verifyNoInteractions(processor);
  }
}
