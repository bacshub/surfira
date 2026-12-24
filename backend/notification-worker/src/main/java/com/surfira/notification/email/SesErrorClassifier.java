package com.surfira.notification.email;

import com.surfira.notification.core.SendResult;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sesv2.model.AccountSuspendedException;
import software.amazon.awssdk.services.sesv2.model.BadRequestException;
import software.amazon.awssdk.services.sesv2.model.LimitExceededException;
import software.amazon.awssdk.services.sesv2.model.MailFromDomainNotVerifiedException;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.NotFoundException;
import software.amazon.awssdk.services.sesv2.model.SendingPausedException;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;
import software.amazon.awssdk.services.sesv2.model.TooManyRequestsException;

/**
 * Maps SES errors to a {@link SendResult}. Problems that may clear up (rate limits, network,
 * AWS errors, account or setup problems) are retryable, including AWS's general "Throttling"
 * error and any HTTP 429, which SES can return without one of its own error types; problems with this one message or
 * recipient are permanent. The error code is the exception's class name.
 */
@Component
public class SesErrorClassifier {

  public SendResult classify(SdkException e) {
    String code = e.getClass().getSimpleName();
    String message = e.getMessage();
    if (e instanceof TooManyRequestsException || e instanceof LimitExceededException) {
      return new SendResult.RetryableFailure(code, message);
    }
    if (e instanceof SendingPausedException || e instanceof AccountSuspendedException
        || e instanceof MailFromDomainNotVerifiedException || e instanceof NotFoundException) {
      return new SendResult.RetryableFailure(code, message);
    }
    if (e instanceof MessageRejectedException || e instanceof BadRequestException) {
      return new SendResult.PermanentFailure(code, message);
    }
    if (e instanceof SesV2Exception ses) {
      return ses.statusCode() >= 500 || ses.statusCode() == 429 || ses.isThrottlingException()
          ? new SendResult.RetryableFailure(code, message)
          : new SendResult.PermanentFailure(code, message);
    }
    // Network errors, timeouts and anything unexpected may clear up.
    return new SendResult.RetryableFailure(code, message);
  }
}
