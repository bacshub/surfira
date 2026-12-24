package com.surfira.notification.whatsapp;

import com.surfira.notification.core.UnknownTemplateException;
import com.surfira.notification.model.Booking;
import com.surfira.notification.model.BookingView;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Builds template parameters from a booking. Template keys match {@code surfira.whatsapp.templates}:
 * <ul>
 *   <li>{@code customer}: name, course, date, booking ID</li>
 *   <li>{@code staff}: booking ID, course, date, name, phone, email</li>
 * </ul>
 * Meta rejects parameters with new lines, tabs or more than 4 spaces in a row, and empty ones,
 * so values are cleaned and an empty value becomes "-".
 */
@Component
public class WhatsAppTemplateMapper {

  public List<String> parameters(String templateKey, Booking booking) {
    BookingView v = BookingView.of(booking);
    List<String> raw = switch (templateKey) {
      case "customer" -> List.of(text(v.customerName()), text(v.courseName()), text(v.date()), text(v.bookingId()));
      case "staff" -> List.of(text(v.bookingId()), text(v.courseName()), text(v.date()), text(v.customerName()),
          text(v.phone()), text(v.email()));
      default -> throw new UnknownTemplateException(templateKey);
    };
    return raw.stream().map(WhatsAppTemplateMapper::clean).toList();
  }

  private static String text(String value) {
    return value == null ? "" : value;
  }

  static String clean(String value) {
    String cleaned = value.replaceAll("[\\r\\n\\t]+", " ").replaceAll(" {2,}", " ").trim();
    return cleaned.isEmpty() ? "-" : cleaned;
  }
}
