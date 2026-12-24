package com.surfira.notification.whatsapp;

import com.surfira.notification.core.SendResult;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Maps WhatsApp Cloud API errors to a {@link SendResult}. Codes come from Meta's published error
 * list. Unknown 4xx codes are permanent; timeouts, network errors, HTTP 429 (too many requests)
 * and 5xx are retryable.
 * Error codes are reported as {@code WHATSAPP_<code>} or {@code WHATSAPP_HTTP_<status>}.
 */
@Component
public class WhatsAppErrorClassifier {

  /**
   * 4, 80007, 130429: rate limits. 131056: too many messages to one number. 131000: unknown error at
   * Meta. 2: Meta's service is temporarily down or overloaded.
   */
  static final Set<Integer> RETRYABLE_CODES = Set.of(2, 4, 80007, 130429, 131056, 131000);

  static final int TOO_MANY_REQUESTS = 429;

  /** Access token expired or revoked. Retryable: the sender refreshes the token once before giving up. */
  static final int TOKEN_EXPIRED = 190;

  public SendResult classify(WhatsAppResponse response) {
    return switch (response) {
      case WhatsAppResponse.Accepted a -> new SendResult.Sent(a.messageId());
      case WhatsAppResponse.TransportError t -> new SendResult.RetryableFailure("WHATSAPP_TRANSPORT", t.message());
      case WhatsAppResponse.Rejected r -> classify(r);
    };
  }

  private SendResult classify(WhatsAppResponse.Rejected r) {
    String code = r.code() != null ? "WHATSAPP_" + r.code() : "WHATSAPP_HTTP_" + r.httpStatus();
    boolean retryable = r.httpStatus() >= 500 || r.httpStatus() == TOO_MANY_REQUESTS
        || (r.code() != null && (RETRYABLE_CODES.contains(r.code()) || r.code() == TOKEN_EXPIRED));
    return retryable
        ? new SendResult.RetryableFailure(code, r.message())
        : new SendResult.PermanentFailure(code, r.message());
  }
}
