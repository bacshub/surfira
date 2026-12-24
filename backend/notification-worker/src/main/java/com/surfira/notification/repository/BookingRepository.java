package com.surfira.notification.repository;

import com.surfira.notification.model.Booking;
import java.util.Optional;

public interface BookingRepository {

  /** Strongly consistent read of the booking. */
  /** @throws InvalidBookingException if the record has a missing or unreadable date */
  Optional<Booking> find(String bookingId);
}
