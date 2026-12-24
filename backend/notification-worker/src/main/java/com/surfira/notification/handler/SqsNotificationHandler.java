package com.surfira.notification.handler;

import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.surfira.notification.core.NotificationProcessor;
import com.surfira.notification.core.ProcessOutcome;
import com.surfira.notification.model.NotificationMessage;
import com.surfira.notification.support.NotificationMetrics;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Processes an SQS batch one message at a time and reports only the messages to retry
 * ({@code ReportBatchItemFailures}). Before reporting a retry it sets the message's visibility
 * timeout to the backoff delay, so SQS delivers it again only after that delay. The delay is set on
 * the queue the message came from (its ARN is in the event), so no queue address is configured.
 */
@Component
public class SqsNotificationHandler {

  private static final Logger log = LoggerFactory.getLogger(SqsNotificationHandler.class);
  private static final JsonMapper JSON = JsonMapper.builder()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
      .build();
  /** {@code arn:aws:sqs:<region>:<account>:<queue name>} */
  private static final Pattern QUEUE_ARN =
      Pattern.compile("arn:aws:sqs:([a-z]{2}(?:-[a-z]+)+-\\d+):(\\d{12}):([A-Za-z0-9_-]{1,80}(?:\\.fifo)?)");

  private final NotificationProcessor processor;
  private final SqsClient sqs;
  private final NotificationMetrics metrics;

  public SqsNotificationHandler(NotificationProcessor processor, SqsClient sqs, NotificationMetrics metrics) {
    this.processor = processor;
    this.sqs = sqs;
    this.metrics = metrics;
  }

  public SQSBatchResponse handle(SQSEvent event) {
    List<SQSBatchResponse.BatchItemFailure> failures = new ArrayList<>();
    for (SQSEvent.SQSMessage record : event.getRecords()) {
      ProcessOutcome outcome = process(record);
      if (outcome == null || outcome.retry()) {
        if (outcome != null) {
          delayRedelivery(record, outcome.delay());
        }
        failures.add(new SQSBatchResponse.BatchItemFailure(record.getMessageId()));
      }
    }
    return new SQSBatchResponse(failures);
  }

  /** Returns null for an unexpected error: SQS retries after the queue's default visibility timeout. */
  private ProcessOutcome process(SQSEvent.SQSMessage record) {
    NotificationMessage msg;
    try {
      msg = JSON.readValue(record.getBody(), NotificationMessage.class);
    } catch (JacksonException e) {
      return unreadable(record, e.getOriginalMessage());
    }
    if (msg == null || !msg.isComplete()) {
      return unreadable(record, "missing or inconsistent fields");
    }
    MDC.put("bookingId", msg.bookingId());
    MDC.put("notificationId", msg.notificationId());
    MDC.put("channel", msg.channel().name());
    try {
      return processor.process(msg);
    } catch (RuntimeException e) {
      log.error("Unexpected error; SQS will retry the message", e);
      return null;
    } finally {
      MDC.clear();
    }
  }

  private ProcessOutcome unreadable(SQSEvent.SQSMessage record, String reason) {
    metrics.unreadable();
    log.atError().addKeyValue("event", "notification.unreadable").addKeyValue("sqsMessageId", record.getMessageId())
        .log("Unreadable SQS message kept for the dead-letter queue: {}", reason);
    return ProcessOutcome.setAside();
  }

  /**
   * Sets when SQS may deliver the message again. If this can't be done, the queue's default
   * visibility timeout applies instead, so the message is still retried.
   */
  private void delayRedelivery(SQSEvent.SQSMessage record, Duration delay) {
    String queueUrl = queueUrl(record.getEventSourceArn());
    if (queueUrl == null) {
      log.warn("The message has no usable queue ARN ({}); the default visibility timeout applies",
          record.getEventSourceArn());
      return;
    }
    try {
      sqs.changeMessageVisibility(ChangeMessageVisibilityRequest.builder()
          .queueUrl(queueUrl)
          .receiptHandle(record.getReceiptHandle())
          .visibilityTimeout((int) delay.toSeconds())
          .build());
    } catch (SdkException e) {
      log.warn("Could not set the retry delay; the default visibility timeout applies", e);
    }
  }

  /**
   * The queue's URL, for example {@code https://sqs.ap-south-1.amazonaws.com/123456789012/booking-notifications}
   * for {@code arn:aws:sqs:ap-south-1:123456789012:booking-notifications}; null if the value is not a queue ARN.
   */
  static String queueUrl(String arn) {
    var match = arn == null ? null : QUEUE_ARN.matcher(arn);
    if (match == null || !match.matches()) {
      return null;
    }
    return "https://sqs." + match.group(1) + ".amazonaws.com/" + match.group(2) + "/" + match.group(3);
  }
}
