package com.surfira.notification.core;

import com.surfira.notification.model.Booking;
import com.surfira.notification.model.NotificationMessage;

/** Tells staff that a notification failed for good. Implemented by the email package. */
public interface StaffAlerts {

  /**
   * Never throws.
   *
   * @param booking null when the booking record is missing or can't be read
   * @return false if the alert was not sent and must be tried again
   */
  boolean send(NotificationMessage msg, Booking booking, int attempts, String code, String message);
}
