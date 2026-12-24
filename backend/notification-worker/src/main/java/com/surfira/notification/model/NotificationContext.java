package com.surfira.notification.model;

/**
 * Everything one send needs, resolved before a sender is called.
 *
 * @param recipientAddress an email address or an E.164 phone number
 * @param attempt          1 for the first send, 2 to 4 for retries
 */
public record NotificationContext(
    NotificationMessage message,
    Booking booking,
    String recipientAddress,
    int attempt) {}
