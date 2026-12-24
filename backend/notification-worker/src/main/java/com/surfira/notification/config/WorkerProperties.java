package com.surfira.notification.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Worker settings ({@code surfira.worker}). With the defaults a failed send is retried after
 * 5 s, 10 s and 20 s; the 4th failed attempt marks the notification FAILED and alerts staff.
 *
 * <p>Limits: SQS can hide a message for at most 12 hours. The lease must be longer than the
 * Lambda timeout (50 s), or two runs could send the same message. The attempts must stay below the
 * queue's 10 receives, or the message reaches the dead-letter queue before staff are alerted.
 */
@Validated
@ConfigurationProperties("surfira.worker")
public record WorkerProperties(
    @NotBlank String tableName,
    @DefaultValue("60s") @DurationMin(seconds = 60) @DurationMax(hours = 12) Duration lease,
    // 1 send + 3 retries
    @DefaultValue("4") @Min(1) @Max(9) int maxAttempts,
    // wait after the 1st failed attempt; doubles each time
    @DefaultValue("5s") @DurationMin(seconds = 1) Duration backoffBase,
    // cap on any single wait
    @DefaultValue("30s") @DurationMin(seconds = 1) @DurationMax(hours = 12) Duration backoffMax,
    // wait before trying a failed staff alert again
    @DefaultValue("5m") @DurationMin(seconds = 1) @DurationMax(hours = 12) Duration alertRetryDelay,
    @NotBlank String failureAlertSubject) {

  @AssertTrue(message = "surfira.worker.backoff-max must not be shorter than backoff-base")
  boolean isBackoffInOrder() {
    return backoffBase == null || backoffMax == null || backoffMax.compareTo(backoffBase) >= 0;
  }
}
