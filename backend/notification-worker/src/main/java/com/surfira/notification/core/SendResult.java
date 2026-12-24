package com.surfira.notification.core;

/**
 * What a sender reports back. Senders never throw for provider errors; the processor alone
 * decides what a result means for DynamoDB and the queue.
 */
public sealed interface SendResult {

  /** The provider accepted the message. */
  record Sent(String providerMessageId) implements SendResult {}

  /** Not sent because the channel is switched off. Final, and not a failure. */
  record Skipped(String reason) implements SendResult {}

  /** May work later: retried with backoff. */
  record RetryableFailure(String code, String message) implements SendResult {}

  /** Will never work for this message or recipient: not retried. */
  record PermanentFailure(String code, String message) implements SendResult {}
}
