package com.surfira.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.surfira.notification.TestData;
import com.surfira.notification.core.UnknownTemplateException;
import org.junit.jupiter.api.Test;

class WhatsAppTemplateMapperTest {

  private final WhatsAppTemplateMapper mapper = new WhatsAppTemplateMapper();

  @Test
  void staffAlertHasAllBookingDetailsInOrder() {
    assertThat(mapper.parameters("staff", TestData.booking())).containsExactly(
        "BK-20270112-7F3K", "3 Day Basic Surfing Course", "Tue, 12 Jan 2027", "Asha Rao", "+91 98765 43210",
        "asha@example.com");
  }

  @Test
  void customerMessageHasNameCourseDateAndBookingId() {
    assertThat(mapper.parameters("customer", TestData.booking())).containsExactly(
        "Asha Rao", "3 Day Basic Surfing Course", "Tue, 12 Jan 2027", "BK-20270112-7F3K");
  }

  @Test
  void newLinesTabsAndRunsOfSpacesAreRemoved() {
    var params = mapper.parameters("customer", TestData.booking("Asha\n\tRao      Junior "));

    assertThat(params.get(0)).isEqualTo("Asha Rao Junior");
  }

  @Test
  void emptyValuesBecomeADash() {
    var params = mapper.parameters("customer", TestData.booking("   "));

    assertThat(params.get(0)).isEqualTo("-");
  }

  @Test
  void unknownTemplateKeyIsRejected() {
    assertThatThrownBy(() -> mapper.parameters("marketing", TestData.booking()))
        .isInstanceOf(UnknownTemplateException.class);
  }
}
