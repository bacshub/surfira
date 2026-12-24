package com.surfira.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.core.SendResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WhatsAppErrorClassifierTest {

  private final WhatsAppErrorClassifier classifier = new WhatsAppErrorClassifier();

  @ParameterizedTest(name = "HTTP {0}, code {1} -> retryable {2}")
  @CsvSource({
      "429, 4,      true",
      "429, 80007,  true",
      "429, 130429, true",
      "400, 131056, true",
      "500, 131000, true",
      "401, 190,    true",
      "503,,        true",
      "429,,        true",
      "429, 100,    true",
      "400, 2,      true",
      "400, 131026, false",
      "400, 132000, false",
      "404, 132001, false",
      "400, 132005, false",
      "400, 132007, false",
      "400, 132012, false",
      "400, 132015, false",
      "400, 132016, false",
      "400, 131030, false",
      "400, 100,    false",
      "403,,        false"
  })
  void classifiesMetaErrors(int status, Integer code, boolean retryable) {
    SendResult result = classifier.classify(new WhatsAppResponse.Rejected(status, code, "error"));

    assertThat(result).isInstanceOf(retryable ? SendResult.RetryableFailure.class : SendResult.PermanentFailure.class);
  }

  @Test
  void timeoutsAreRetryable() {
    assertThat(classifier.classify(new WhatsAppResponse.TransportError("Timed out")))
        .isEqualTo(new SendResult.RetryableFailure("WHATSAPP_TRANSPORT", "Timed out"));
  }

  @Test
  void errorCodesNameMetaCodeOrHttpStatus() {
    assertThat(classifier.classify(new WhatsAppResponse.Rejected(400, 131026, "x")))
        .isEqualTo(new SendResult.PermanentFailure("WHATSAPP_131026", "x"));
    assertThat(classifier.classify(new WhatsAppResponse.Rejected(502, null, "x")))
        .isEqualTo(new SendResult.RetryableFailure("WHATSAPP_HTTP_502", "x"));
  }
}
