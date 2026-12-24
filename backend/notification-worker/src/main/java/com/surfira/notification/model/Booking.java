package com.surfira.notification.model;

import java.time.Instant;
import java.time.LocalDate;

/** A booking as stored by the booking API in DynamoDB. */
public record Booking(
    String bookingId,
    String courseSlug,
    String courseName,
    String customerName,
    String phoneE164,
    String email,
    LocalDate date,
    boolean whatsappConsent,
    Instant createdAt) {}
