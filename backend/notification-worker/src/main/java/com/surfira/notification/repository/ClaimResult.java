package com.surfira.notification.repository;

import com.surfira.notification.model.NotificationStatus;

/** Outcome of trying to claim a notification for sending. */
public sealed interface ClaimResult {

  /** This invocation may send. {@code attempt} counts from 1. */
  record Claimed(int attempt) implements ClaimResult {}

  /** Already SENT or SKIPPED, or FAILED and staff were alerted: a duplicate delivery of the message. */
  record AlreadyDone(NotificationStatus status) implements ClaimResult {}

  /** FAILED, but staff were not alerted yet: only the alert must be sent, with the recorded failure. */
  record AlertPending(int attempts, String errorCode, String errorMessage) implements ClaimResult {}

  /** Another invocation holds a live lease and is sending right now. */
  record Busy() implements ClaimResult {}

  /** No notification record exists. */
  record NotFound() implements ClaimResult {}

  /**
   * The record can never be claimed: it has no status, an unknown one, or is SENDING without a
   * lease. {@code problem} says which, for the log.
   */
  record Unusable(String problem) implements ClaimResult {}
}
