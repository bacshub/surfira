package com.surfira.booking;

/**
 * Body of {@code POST /bookings}, as sent by the booking form.
 *
 * @param requestId random UUID made by the form; sending the same one again never books twice
 * @param website   hidden field that people never see; only bots fill it in
 */
public record BookingRequest(
    String requestId,
    String course,
    String name,
    String phone,
    String email,
    String date,
    Boolean whatsappConsent,
    String website) {}
