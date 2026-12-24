package com.surfira.notification.core;

import com.surfira.notification.config.EmailProperties;
import com.surfira.notification.config.StaffProperties;
import com.surfira.notification.config.StaffProperties.StaffWhatsApp;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationMessage;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Turns a message's {@code recipientKey} into an address: {@code customer} is the booking's email
 * or phone; {@code staff-inbox} is the staff email; any other key is a staff WhatsApp number.
 */
@Component
public class RecipientResolver {

  static final String CUSTOMER = NotificationMessage.CUSTOMER_KEY;
  static final String STAFF_INBOX = "staff-inbox";

  private final EmailProperties email;
  private final StaffProperties staff;

  public RecipientResolver(EmailProperties email, StaffProperties staff) {
    this.email = email;
    this.staff = staff;
  }

  /** The email address or E.164 number to send to. */
  public String resolve(NotificationMessage msg, Booking booking) {
    String key = msg.recipientKey();
    if (CUSTOMER.equals(key)) {
      return msg.channel() == Channel.EMAIL ? booking.email() : booking.phoneE164();
    }
    if (msg.channel() == Channel.EMAIL && STAFF_INBOX.equals(key)) {
      return email.staffInbox();
    }
    if (msg.channel() == Channel.WHATSAPP) {
      return staffMember(key).map(StaffWhatsApp::number)
          .orElseThrow(() -> new UnknownRecipientException(msg.channel(), key));
    }
    throw new UnknownRecipientException(msg.channel(), key);
  }

  /** A name for people to read, for example "Karthik" or "Customer". */
  public String displayName(NotificationMessage msg) {
    String key = msg.recipientKey();
    if (CUSTOMER.equals(key)) {
      return "Customer";
    }
    if (STAFF_INBOX.equals(key)) {
      return "Staff inbox";
    }
    return staffMember(key).map(StaffWhatsApp::name).orElse(key);
  }

  private Optional<StaffWhatsApp> staffMember(String key) {
    return staff.staffWhatsapp().stream().filter(s -> s.key().equals(key)).findFirst();
  }

  /** The message names a recipient that is not configured. */
  public static class UnknownRecipientException extends RuntimeException {
    public UnknownRecipientException(Channel channel, String key) {
      super("No " + channel.label() + " recipient configured for key '" + key + "'");
    }
  }
}
