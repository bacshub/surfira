package com.surfira.booking;

import java.time.Instant;
import java.time.LocalDate;

/** A valid booking, ready to save. */
public record Booking(
    String bookingId,
    String requestId,
    String course,
    String courseName,
    String name,
    String phoneE164,
    String email,
    LocalDate date,
    boolean whatsappConsent,
    Instant createdAt) {}
