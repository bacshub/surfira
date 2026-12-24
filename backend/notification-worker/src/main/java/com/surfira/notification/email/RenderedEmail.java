package com.surfira.notification.email;

/** A rendered email: subject plus HTML and plain-text bodies. */
public record RenderedEmail(String subject, String html, String text) {}
