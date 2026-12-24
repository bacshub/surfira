package com.surfira.notification.whatsapp.dto;

import java.util.List;

/** Successful response: {@code messages[0].id} is the WhatsApp message ID ({@code wamid...}). */
public record SendMessageResponse(List<Contact> contacts, List<Message> messages) {

  public record Contact(String input, String waId) {}

  public record Message(String id) {}
}
