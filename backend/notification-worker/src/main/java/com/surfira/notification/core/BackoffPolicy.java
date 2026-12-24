package com.surfira.notification.core;

import com.surfira.notification.config.WorkerProperties;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Exponential backoff: delay = min(base × 2^(failedAttempt − 1), max). With the defaults
 * (base 5 s, max 30 s) the retries come 5 s, 10 s and 20 s after each failure.
 */
@Component
public class BackoffPolicy {

  private final WorkerProperties props;

  public BackoffPolicy(WorkerProperties props) {
    this.props = props;
  }

  /** How long to wait before the next attempt, after attempt {@code failedAttempt} failed (counts from 1). */
  public Duration delayAfter(int failedAttempt) {
    int doublings = Math.min(Math.max(failedAttempt - 1, 0), 20);
    long ms = Math.min(props.backoffBase().toMillis() << doublings, props.backoffMax().toMillis());
    return Duration.ofSeconds(Math.max(1, Math.round(ms / 1000.0)));  // SQS visibility is set in whole seconds
  }
}
