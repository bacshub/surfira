package com.surfira.notification.email;

import com.surfira.notification.model.BookingView;

/**
 * Content of the alert email sent to staff when a notification fails for good.
 *
 * @param booking            null when the booking record itself is missing
 * @param customerNotification true when the failed notification was for the customer
 * @param configProblem       true when the error points at our setup (token, domain, template)
 */
public record FailureAlert(
    String bookingId,
    String channel,
    String recipientName,
    String recipientAddress,
    String template,
    String errorCode,
    String errorMessage,
    int attempts,
    String lastAttemptAt,
    BookingView booking,
    boolean customerNotification,
    boolean configProblem) {}
