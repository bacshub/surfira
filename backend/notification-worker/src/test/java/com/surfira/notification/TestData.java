package com.surfira.notification;

import com.surfira.notification.config.ContactProperties;
import com.surfira.notification.config.EmailProperties;
import com.surfira.notification.config.StaffProperties;
import com.surfira.notification.config.WhatsAppProperties;
import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.Channel;
import com.surfira.notification.model.NotificationMessage;
import com.surfira.notification.model.RecipientType;
import com.surfira.notification.support.NotificationMetrics;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** Shared test fixtures, matching application.yml. */
public final class TestData {

  public static final String BOOKING_ID = "BK-20270112-7F3K";
  public static final Instant NOW = Instant.parse("2027-01-10T04:11:07Z");
  public static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private TestData() {}

  public static WorkerProperties worker() {
    return new WorkerProperties("surfira-bookings", Duration.ofSeconds(60), 4, Duration.ofSeconds(5), Duration.ofSeconds(30),
        Duration.ofMinutes(5), "Action needed: {channel} to {recipient} failed for booking {bookingId}");
  }

  public static EmailProperties email(boolean enabled) {
    return new EmailProperties(enabled, "bookings@surfira.test", "SURFIRA Surf School", "staff@surfira.test",
        "staff@surfira.test", "surfira-transactional", Map.of(
            "customer-ack", new EmailProperties.EmailTemplate("We've received your SURFIRA booking request ({bookingId})"),
            "staff-alert", new EmailProperties.EmailTemplate("New booking: {course}, {date}, {name}")));
  }

  public static WhatsAppProperties whatsApp(URI baseUrl, Duration readTimeout) {
    return new WhatsAppProperties(true, baseUrl, "v21.0", "12345", "surfira/whatsapp/access-token",
        Duration.ofSeconds(2), readTimeout, Map.of(
            "customer", new WhatsAppProperties.WaTemplate("booking_received_customer", "en"),
            "staff", new WhatsAppProperties.WaTemplate("booking_alert_staff", "en")));
  }

  public static StaffProperties staff() {
    return new StaffProperties(List.of(
        new StaffProperties.StaffWhatsApp("surfira", "SURFIRA", "+919004106620"),
        new StaffProperties.StaffWhatsApp("karthik", "Karthik", "+919632189321")));
  }

  public static ContactProperties contact() {
    return new ContactProperties("+91 70218 42273", "+91 90041 06620", "Ashwem Beach, Goa");
  }

  public static Booking booking() {
    return booking("Asha Rao");
  }

  public static Booking booking(String customerName) {
    return new Booking(BOOKING_ID, "3-day-basic", "3 Day Basic Surfing Course", customerName, "+919876543210",
        "asha@example.com", LocalDate.of(2027, 1, 12), true, Instant.parse("2027-01-10T04:00:00Z"));
  }

  public static NotificationMessage customerEmail() {
    return message(Channel.EMAIL, RecipientType.CUSTOMER, "CUSTOMER", "customer", "customer-ack");
  }

  public static NotificationMessage staffEmail() {
    return message(Channel.EMAIL, RecipientType.STAFF, "STAFF_INBOX", "staff-inbox", "staff-alert");
  }

  public static NotificationMessage karthikWhatsApp() {
    return message(Channel.WHATSAPP, RecipientType.STAFF, "STAFF_KARTHIK", "karthik", "booking_alert_staff");
  }

  public static NotificationMessage customerWhatsApp() {
    return message(Channel.WHATSAPP, RecipientType.CUSTOMER, "CUSTOMER", "customer", "booking_received_customer");
  }

  public static NotificationMessage message(Channel channel, RecipientType type, String suffix, String key,
      String template) {
    return new NotificationMessage(BOOKING_ID + "#" + channel + "#" + suffix, BOOKING_ID, channel, type, key, template);
  }

  /** Metrics that write to a buffer; read it with {@link MetricsBuffer#text()}. */
  public static MetricsBuffer metrics() {
    return new MetricsBuffer();
  }

  public static final class MetricsBuffer {
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    public final NotificationMetrics metrics = new NotificationMetrics(new PrintStream(bytes, true, StandardCharsets.UTF_8), CLOCK);

    public String text() {
      return bytes.toString(StandardCharsets.UTF_8);
    }
  }
}
