package com.surfira.notification.whatsapp.dto;

import java.util.List;

/**
 * Body of {@code POST /{version}/{phone-number-id}/messages} for a template message.
 * Field names are written in snake_case.
 */
public record SendMessageRequest(
    String messagingProduct,
    String recipientType,
    String to,
    String type,
    Template template) {

  /** A template message with body parameters, in order {{1}}, {{2}}, ... */
  public static SendMessageRequest template(String toDigits, String name, String language, List<String> parameters) {
    var body = new Component("body", parameters.stream().map(p -> new Parameter("text", p)).toList());
    return new SendMessageRequest("whatsapp", "individual", toDigits, "template",
        new Template(name, new Language(language), List.of(body)));
  }

  public record Template(String name, Language language, List<Component> components) {}

  public record Language(String code) {}

  public record Component(String type, List<Parameter> parameters) {}

  public record Parameter(String type, String text) {}
}
