package com.surfira.notification.whatsapp;

/** Outcome of one call to the WhatsApp Cloud API. */
public sealed interface WhatsAppResponse {

  /** HTTP 2xx: Meta accepted the message. */
  record Accepted(String messageId) implements WhatsAppResponse {}

  /** HTTP 4xx or 5xx. {@code code} is Meta's error code, when the body had one. */
  record Rejected(int httpStatus, Integer code, String message) implements WhatsAppResponse {}

  /** No HTTP response: timeout or network error. */
  record TransportError(String message) implements WhatsAppResponse {}
}
