package com.surfira.notification.model;

/** How a notification is delivered. */
public enum Channel {
  EMAIL("Email"),
  WHATSAPP("WhatsApp");

  private final String label;

  Channel(String label) {
    this.label = label;
  }

  /** Name shown to people, for example in alert emails. */
  public String label() {
    return label;
  }
}
