package com.surfira.notification.core;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.surfira.notification.model.Channel;
import java.util.List;
import org.junit.jupiter.api.Test;

class SenderRegistryTest {

  private static NotificationSender sender(Channel channel) {
    NotificationSender sender = mock(NotificationSender.class);
    when(sender.channel()).thenReturn(channel);
    return sender;
  }

  @Test
  void twoSendersForOneChannelStopStartUp() {
    assertThatThrownBy(() -> new SenderRegistry(List.of(sender(Channel.EMAIL), sender(Channel.EMAIL))))
        .isInstanceOf(IllegalStateException.class).hasMessageContaining("Two senders");
  }

  @Test
  void channelWithoutASenderIsAnError() {
    var registry = new SenderRegistry(List.of(sender(Channel.EMAIL)));

    assertThatThrownBy(() -> registry.forChannel(Channel.WHATSAPP)).isInstanceOf(IllegalStateException.class);
  }
}
