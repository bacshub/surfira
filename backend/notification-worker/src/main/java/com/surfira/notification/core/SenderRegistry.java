package com.surfira.notification.core;

import com.surfira.notification.model.Channel;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Picks the sender for a channel. Start-up fails if two senders claim the same channel. */
@Component
public class SenderRegistry {

  private final Map<Channel, NotificationSender> senders = new EnumMap<>(Channel.class);

  public SenderRegistry(List<NotificationSender> senders) {
    for (NotificationSender sender : senders) {
      if (this.senders.putIfAbsent(sender.channel(), sender) != null) {
        throw new IllegalStateException("Two senders for channel " + sender.channel());
      }
    }
  }

  public NotificationSender forChannel(Channel channel) {
    NotificationSender sender = senders.get(channel);
    if (sender == null) {
      throw new IllegalStateException("No sender for channel " + channel);
    }
    return sender;
  }
}
