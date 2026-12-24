package com.surfira.notification.repository;

import java.time.Duration;
import java.time.Instant;

/**
 * Status changes of a notification record. Every change is conditional, so two invocations can
 * never both send the same notification. The {@code mark*} methods only apply while the record is
 * SENDING; if another invocation took over after the lease expired, they log a warning and do nothing.
 */
public interface NotificationRepository {

  /** PENDING (or SENDING with an expired lease) to SENDING, and adds 1 to {@code attempts}. */
  ClaimResult claim(String bookingId, String notificationId, Instant now, Duration lease);

  void markSent(String bookingId, String notificationId, String providerMessageId, Instant now);

  /** Final: the channel is switched off, so nothing was sent. */
  void markSkipped(String bookingId, String notificationId, String reason, Instant now);

  /** Back to PENDING, to be claimed again when SQS redelivers the message. */
  void markRetry(String bookingId, String notificationId, String code, String message, Instant now);

  void markFailed(String bookingId, String notificationId, String code, String message, Instant now);

  /** Records that SES accepted the staff alert. Returns false if it was already recorded. */
  boolean markAlertSent(String bookingId, String notificationId, Instant now);
}
