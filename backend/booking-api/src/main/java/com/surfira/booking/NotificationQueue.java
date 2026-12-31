package com.surfira.booking;

import java.util.ArrayList;
import java.util.List;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import tools.jackson.databind.json.JsonMapper;

/** Puts notifications on the SQS queue that the notification worker reads. */
public class NotificationQueue {

  private static final int TRIES = 2;
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final SqsClient sqs;
  private final String queueUrl;

  public NotificationQueue(SqsClient sqs, String queueUrl) {
    this.sqs = sqs;
    this.queueUrl = queueUrl;
  }

  /** Queues every notification (at most 10, the SQS batch limit), or throws. */
  public void send(List<Notification> notifications) {
    List<SendMessageBatchRequestEntry> waiting = new ArrayList<>();
    for (int i = 0; i < notifications.size(); i++) {
      waiting.add(SendMessageBatchRequestEntry.builder()
          .id(Integer.toString(i))
          .messageBody(JSON.writeValueAsString(notifications.get(i)))
          .build());
    }
    List<String> codes = List.of();
    for (int attempt = 1; attempt <= TRIES && !waiting.isEmpty(); attempt++) {
      List<SendMessageBatchRequestEntry> batch = List.copyOf(waiting);
      List<BatchResultErrorEntry> failed = sqs.sendMessageBatch(r -> r.queueUrl(queueUrl).entries(batch)).failed();
      List<String> failedIds = failed.stream().map(BatchResultErrorEntry::id).toList();
      codes = failed.stream().map(BatchResultErrorEntry::code).distinct().toList();
      waiting.removeIf(entry -> !failedIds.contains(entry.id()));
    }
    if (!waiting.isEmpty()) {
      throw new IllegalStateException(waiting.size() + " notifications could not be queued: " + codes);
    }
  }
}
