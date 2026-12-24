package com.surfira.notification.config;

import org.springframework.stereotype.Component;

/**
 * Settings rules that involve more than one group, checked when the worker starts. Staff are told
 * about a failed notification by email, so email must be on whenever WhatsApp is on; otherwise a
 * failed WhatsApp message would reach nobody.
 */
@Component
class ChannelSettingsCheck {

  ChannelSettingsCheck(EmailProperties email, WhatsAppProperties whatsapp) {
    if (whatsapp.enabled() && !email.enabled()) {
      throw new IllegalStateException("surfira.whatsapp.enabled is true but surfira.email.enabled is false: "
          + "failure alerts are sent by email, so switch email on or WhatsApp off");
    }
  }
}
