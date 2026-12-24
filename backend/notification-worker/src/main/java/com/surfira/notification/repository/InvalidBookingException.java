package com.surfira.notification.repository;

import com.surfira.notification.model.Booking;

/** The booking record exists but can't be used. Sending again can't succeed until the record is corrected. */
public class InvalidBookingException extends RuntimeException {

  private final transient Booking booking;

  /** @param booking the fields that could be read, so staff can still contact the customer */
  public InvalidBookingException(Booking booking, String message) {
    super(message);
    this.booking = booking;
  }

  public Booking booking() {
    return booking;
  }
}
