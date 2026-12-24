package com.surfira.notification.core;

import java.time.Duration;

/**
 * done: delete the message from the queue. retry: hide it for {@code delay}, then SQS delivers it again.
 * A message SQS has delivered 10 times goes to the dead-letter queue instead.
 */
public record ProcessOutcome(boolean retry, Duration delay) {

  public static ProcessOutcome done() {
    return new ProcessOutcome(false, Duration.ZERO);
  }

  public static ProcessOutcome retryAfter(Duration delay) {
    return new ProcessOutcome(true, delay);
  }

  /** How long a message the worker can't use waits between deliveries: about 5 minutes to the dead-letter queue. */
  static final Duration SET_ASIDE_DELAY = Duration.ofSeconds(30);

  /**
   * For a message the worker can't use: keep it in the queue until SQS moves it to the dead-letter
   * queue, rather than deleting it, so it can be inspected and sent again.
   */
  public static ProcessOutcome setAside() {
    return retryAfter(SET_ASIDE_DELAY);
  }
}
