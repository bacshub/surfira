package com.surfira.booking;

import java.util.Map;

/** The request can't be booked as sent. {@code errors} maps each form field to a message for the customer. */
public class InvalidBookingException extends RuntimeException {

  private final transient Map<String, String> errors;

  public InvalidBookingException(Map<String, String> errors) {
    super("Invalid fields: " + errors.keySet());
    this.errors = Map.copyOf(errors);
  }

  public Map<String, String> errors() {
    return errors;
  }
}
