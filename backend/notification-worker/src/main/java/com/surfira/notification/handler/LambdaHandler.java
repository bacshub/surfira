package com.surfira.notification.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.surfira.notification.NotificationWorkerApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * AWS Lambda entry point: {@code com.surfira.notification.handler.LambdaHandler::handleRequest}.
 * The Spring context starts once per Lambda instance, during initialisation, so SnapStart can
 * snapshot it. The Lambda runtime itself turns the SQS event JSON into an {@link SQSEvent}.
 */
public class LambdaHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {

  private static final ConfigurableApplicationContext CONTEXT =
      new SpringApplicationBuilder(NotificationWorkerApplication.class)
          .web(WebApplicationType.NONE)
          .run();

  private final SqsNotificationHandler handler = CONTEXT.getBean(SqsNotificationHandler.class);

  @Override
  public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
    return handler.handle(event);
  }
}
