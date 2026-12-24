package com.surfira.notification.model;

/**
 * Status of a notification record in DynamoDB. SENT, FAILED and SKIPPED are final. SKIPPED means
 * the channel was switched off ({@code surfira.email.enabled} or {@code surfira.whatsapp.enabled}).
 */
public enum NotificationStatus {
  PENDING,
  SENDING,
  SENT,
  FAILED,
  SKIPPED
}
