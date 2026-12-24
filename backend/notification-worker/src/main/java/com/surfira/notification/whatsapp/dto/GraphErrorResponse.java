package com.surfira.notification.whatsapp.dto;

/** Error response from the Graph API. */
public record GraphErrorResponse(GraphError error) {

  public record GraphError(String message, String type, Integer code, Integer errorSubcode, String fbtraceId) {}
}
