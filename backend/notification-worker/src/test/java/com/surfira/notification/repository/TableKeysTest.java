package com.surfira.notification.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

class TableKeysTest {

  @Test
  void bookingAndItsNotificationsShareThePartitionKey() {
    assertThat(TableKeys.booking("BK-1")).isEqualTo(Map.of(
        "pk", AttributeValue.fromS("BOOKING#BK-1"), "sk", AttributeValue.fromS("META")));
    assertThat(TableKeys.notification("BK-1", "BK-1#WHATSAPP#STAFF_KARTHIK")).isEqualTo(Map.of(
        "pk", AttributeValue.fromS("BOOKING#BK-1"), "sk", AttributeValue.fromS("NOTIF#WHATSAPP#STAFF_KARTHIK")));
  }

  @Test
  void notificationOfAnotherBookingIsRefused() {
    assertThatThrownBy(() -> TableKeys.notification("BK-1", "BK-2#EMAIL#CUSTOMER"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> TableKeys.notification("BK-1", "BK-1#"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
