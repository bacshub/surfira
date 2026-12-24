package com.surfira.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException;
import software.amazon.awssdk.services.sesv2.model.MessageTag;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;

class SesMailerTest {

  private final SesV2Client ses = mock(SesV2Client.class);
  private final SesMailer mailer = new SesMailer(ses, TestData.email(true));
  private final RenderedEmail email = new RenderedEmail("New booking: Asha Rao", "<p>Hello</p>", "Hello");

  private SendEmailRequest sent() {
    var request = ArgumentCaptor.forClass(SendEmailRequest.class);
    verify(ses).sendEmail(request.capture());
    return request.getValue();
  }

  @Test
  void sendsFromTheSurfiraSenderWithTheConfigurationSetAndReturnsTheSesId() {
    when(ses.sendEmail(any(SendEmailRequest.class))).thenReturn(SendEmailResponse.builder().messageId("ses-1").build());

    String id = mailer.send("asha@example.com", "staff@surfira.test", email, Map.of("template", "customer-ack"));

    SendEmailRequest request = sent();
    assertThat(id).isEqualTo("ses-1");
    assertThat(request.fromEmailAddress()).isEqualTo("SURFIRA Surf School <bookings@surfira.test>");
    assertThat(request.destination().toAddresses()).containsExactly("asha@example.com");
    assertThat(request.replyToAddresses()).containsExactly("staff@surfira.test");
    assertThat(request.configurationSetName()).isEqualTo("surfira-transactional");
  }

  @Test
  void sendsSubjectHtmlAndTextAsUtf8() {
    when(ses.sendEmail(any(SendEmailRequest.class))).thenReturn(SendEmailResponse.builder().messageId("ses-1").build());

    mailer.send("asha@example.com", "staff@surfira.test", email, Map.of());

    var message = sent().content().simple();
    assertThat(message.subject().data()).isEqualTo("New booking: Asha Rao");
    assertThat(message.body().html().data()).isEqualTo("<p>Hello</p>");
    assertThat(message.body().text().data()).isEqualTo("Hello");
    assertThat(message.subject().charset()).isEqualTo("UTF-8");
    assertThat(message.body().html().charset()).isEqualTo("UTF-8");
    assertThat(message.body().text().charset()).isEqualTo("UTF-8");
  }

  @Test
  void tagValuesAreCleanedToWhatSesAccepts() {
    when(ses.sendEmail(any(SendEmailRequest.class))).thenReturn(SendEmailResponse.builder().messageId("ses-1").build());
    Map<String, String> tags = new LinkedHashMap<>();
    tags.put("bookingId", "BK-20270112-7F3K");
    tags.put("template", "notification failed#1");
    tags.put("empty", null);

    mailer.send("asha@example.com", "staff@surfira.test", email, tags);

    assertThat(sent().emailTags()).extracting(MessageTag::name, MessageTag::value).containsExactly(
        org.assertj.core.groups.Tuple.tuple("bookingId", "BK-20270112-7F3K"),
        org.assertj.core.groups.Tuple.tuple("template", "notification_failed_1"),
        org.assertj.core.groups.Tuple.tuple("empty", "none"));
  }

  @Test
  void sesErrorsReachTheCaller() {
    when(ses.sendEmail(any(SendEmailRequest.class)))
        .thenThrow(MessageRejectedException.builder().message("Email address is on the suppression list").build());

    assertThatThrownBy(() -> mailer.send("asha@example.com", "staff@surfira.test", email, Map.of()))
        .isInstanceOf(MessageRejectedException.class);
  }
}
