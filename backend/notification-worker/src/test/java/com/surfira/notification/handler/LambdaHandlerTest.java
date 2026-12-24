package com.surfira.notification.handler;

import static org.assertj.core.api.Assertions.assertThat;

import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Starts the worker the way AWS Lambda does: through LambdaHandler, with the real application.yml
 * and the settings given as on the Lambda. Nothing is sent: the batch is empty.
 */
class LambdaHandlerTest {

  private static final Map<String, String> LAMBDA_SETTINGS = Map.of(
      "SURFIRA_EMAIL_FROM_ADDRESS", "bookings@surfira.test",
      "SURFIRA_STAFF_EMAIL", "staff@surfira.test",
      "WHATSAPP_API_VERSION", "v23.0",
      "WHATSAPP_PHONE_NUMBER_ID", "123456789");

  @BeforeAll
  static void lambdaSettings() {
    LAMBDA_SETTINGS.forEach(System::setProperty);
  }

  @AfterAll
  static void clearSettings() {
    LAMBDA_SETTINGS.keySet().forEach(System::clearProperty);
  }

  @Test
  void startsTheWorkerAndAnswersAnSqsBatch() {
    var event = new SQSEvent();
    event.setRecords(List.of());

    var response = new LambdaHandler().handleRequest(event, null);

    assertThat(response.getBatchItemFailures()).isEmpty();
  }
}
