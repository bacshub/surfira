package com.surfira.notification.core;

import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationContext;

/** Sends one notification on one channel. One implementation per {@link Channel}. */
public interface NotificationSender {

  Channel channel();

  SendResult send(NotificationContext ctx);
}
