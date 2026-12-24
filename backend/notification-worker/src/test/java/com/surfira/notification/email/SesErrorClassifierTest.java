package com.surfira.notification.email;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.core.SendResult;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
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

class SesErrorClassifierTest {

  private final SesErrorClassifier classifier = new SesErrorClassifier();

  static Stream<Arguments> errors() {
    return Stream.of(
        Arguments.of(TooManyRequestsException.builder().message("slow down").build(), true),
        Arguments.of(LimitExceededException.builder().message("limit").build(), true),
        Arguments.of(SdkClientException.create("timeout"), true),
        Arguments.of(SesV2Exception.builder().statusCode(503).message("unavailable").build(), true),
        Arguments.of(SendingPausedException.builder().message("paused").build(), true),
        Arguments.of(AccountSuspendedException.builder().message("suspended").build(), true),
        Arguments.of(MailFromDomainNotVerifiedException.builder().message("not verified").build(), true),
        Arguments.of(NotFoundException.builder().message("no config set").build(), true),
        Arguments.of(SesV2Exception.builder().statusCode(400).message("rate exceeded")
            .awsErrorDetails(AwsErrorDetails.builder().errorCode("Throttling").build()).build(), true),
        Arguments.of(SesV2Exception.builder().statusCode(429).message("too many requests").build(), true),
        Arguments.of(MessageRejectedException.builder().message("suppressed").build(), false),
        Arguments.of(BadRequestException.builder().message("bad").build(), false),
        Arguments.of(SesV2Exception.builder().statusCode(400).message("other").build(), false));
  }

  @ParameterizedTest
  @MethodSource("errors")
  void classifiesEachSesError(SdkException error, boolean retryable) {
    SendResult result = classifier.classify(error);

    if (retryable) {
      assertThat(result).isInstanceOf(SendResult.RetryableFailure.class);
    } else {
      assertThat(result).isInstanceOf(SendResult.PermanentFailure.class);
    }
  }

  @ParameterizedTest
  @MethodSource("errors")
  void errorCodeIsTheExceptionName(SdkException error, boolean retryable) {
    SendResult result = classifier.classify(error);
    String code = result instanceof SendResult.RetryableFailure r ? r.code() : ((SendResult.PermanentFailure) result).code();

    assertThat(code).isEqualTo(error.getClass().getSimpleName());
  }
}
