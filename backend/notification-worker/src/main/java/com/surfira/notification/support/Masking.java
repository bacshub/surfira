package com.surfira.notification.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Masks personal data for logs: {@code +91******9321} and {@code s***f@surfira.test}.
 */
public final class Masking {

  private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  /**
   * 10 to 15 digits, maybe with a leading + and single spaces or dashes between them. Not when
   * joined to letters, dashes or colons, so booking IDs, error codes, request IDs and AWS account
   * IDs in ARNs are kept.
   */
  private static final Pattern PHONE = Pattern.compile("(?<![\\w:+-])\\+?\\d(?:[ -]?\\d){9,14}(?![\\w-])");

  private Masking() {}

  /** Masks every email address and phone number in free text, such as an error message from SES or Meta. */
  public static String text(String value) {
    if (value == null) {
      return null;
    }
    String masked = EMAIL.matcher(value).replaceAll(m -> Matcher.quoteReplacement(email(m.group())));
    return PHONE.matcher(masked).replaceAll(m -> Matcher.quoteReplacement(phone(m.group())));
  }

  /** Masks an email address or phone number, whichever the value is. */
  public static String recipient(String value) {
    if (value == null) {
      return null;
    }
    return value.contains("@") ? email(value) : phone(value);
  }

  /** Keeps the country code (first 2 digits after +) and the last 4 digits. */
  public static String phone(String e164) {
    if (e164 == null) {
      return null;
    }
    String digits = e164.replaceAll("\\D", "");
    if (digits.length() <= 6) {
      return "******";
    }
    return "+" + digits.substring(0, 2) + "******" + digits.substring(digits.length() - 4);
  }

  /** Keeps the first and last character of the local part, and the domain. */
  public static String email(String email) {
    if (email == null) {
      return null;
    }
    int at = email.lastIndexOf('@');
    if (at <= 0) {
      return "***";
    }
    String local = email.substring(0, at);
    String domain = email.substring(at);
    if (local.length() <= 2) {
      return local.charAt(0) + "*" + domain;
    }
    return local.charAt(0) + "*".repeat(local.length() - 2) + local.charAt(local.length() - 1) + domain;
  }
}
