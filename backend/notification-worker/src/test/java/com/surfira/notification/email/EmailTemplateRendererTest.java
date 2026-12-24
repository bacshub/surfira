package com.surfira.notification.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.surfira.notification.TestData;
import com.surfira.notification.core.UnknownTemplateException;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;
import com.surfira.notification.model.RecipientType;
import org.junit.jupiter.api.Test;

class EmailTemplateRendererTest {

  private final EmailTemplateRenderer renderer =
      new EmailTemplateRenderer(TestData.email(true), TestData.worker(), TestData.contact());

  @Test
  void customerAcknowledgementHasTheBookingDetails() {
    var email = renderer.render(new NotificationContext(TestData.customerEmail(), TestData.booking(), "asha@example.com", 1));

    assertThat(email.subject()).isEqualTo("We've received your SURFIRA booking request (BK-20270112-7F3K)");
    assertThat(email.html())
        .contains("Asha Rao", "BK-20270112-7F3K", "3 Day Basic Surfing Course", "Tue, 12 Jan 2027", "+91 98765 43210")
        .contains("+91 70218 42273", "+91 90041 06620", "Ashwem Beach, Goa");
    assertThat(email.text()).contains("Hi Asha Rao,", "Date:           Tue, 12 Jan 2027");
  }

  @Test
  void staffAlertHasEveryField() {
    var email = renderer.render(new NotificationContext(TestData.staffEmail(), TestData.booking(), "staff@surfira.test", 1));

    assertThat(email.subject()).isEqualTo("New booking: 3 Day Basic Surfing Course, Tue, 12 Jan 2027, Asha Rao");
    assertThat(email.text())
        .contains("Asha Rao", "+91 98765 43210", "asha@example.com", "3 Day Basic Surfing Course", "Tue, 12 Jan 2027");
  }

  @Test
  void customerInputIsEscapedInHtml() {
    var booking = TestData.booking("<b>Asha</b>");
    var email = renderer.render(new NotificationContext(TestData.staffEmail(), booking, "staff@surfira.test", 1));

    assertThat(email.html()).contains("&lt;b&gt;Asha&lt;/b&gt;").doesNotContain("<b>Asha</b>");
  }

  @Test
  void aNameCannotInjectEmailHeadersIntoTheSubject() {
    var booking = TestData.booking("Asha\r\nBcc: someone@example.com");
    var email = renderer.render(new NotificationContext(TestData.staffEmail(), booking, "staff@surfira.test", 1));

    assertThat(email.subject()).doesNotContain("\r").doesNotContain("\n");
  }

  @Test
  void unknownTemplateIsRejected() {
    var msg = TestData.message(Channel.EMAIL, RecipientType.CUSTOMER, "CUSTOMER", "customer", "no-such-template");

    assertThatThrownBy(() -> renderer.render(new NotificationContext(msg, TestData.booking(), "a@b.c", 1)))
        .isInstanceOf(UnknownTemplateException.class);
  }
}
