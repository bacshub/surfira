package com.surfira.notification.core;

/** The message names a template that is not configured. A permanent failure. */
public class UnknownTemplateException extends RuntimeException {

  public UnknownTemplateException(String template) {
    super("Template '" + template + "' is not configured");
  }
}
