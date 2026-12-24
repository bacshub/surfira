package com.surfira.notification.repository;

import com.surfira.notification.config.BookingProperties;
import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.model.Booking;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;

/**
 * Reads booking items written by the booking API. Attributes: {@code course} (slug),
 * optional {@code courseName}, {@code name}, {@code phone} (E.164), {@code email},
 * {@code date} (ISO), {@code whatsappConsent}, {@code createdAt} (ISO instant).
 */
@Repository
public class DynamoDbBookingRepository implements BookingRepository {

  private final DynamoDbClient dynamoDb;
  private final String tableName;
  private final BookingProperties bookingProps;

  public DynamoDbBookingRepository(DynamoDbClient dynamoDb, WorkerProperties workerProps, BookingProperties bookingProps) {
    this.dynamoDb = dynamoDb;
    this.tableName = workerProps.tableName();
    this.bookingProps = bookingProps;
  }

  @Override
  public Optional<Booking> find(String bookingId) {
    var response = dynamoDb.getItem(r -> r.tableName(tableName).key(TableKeys.booking(bookingId)).consistentRead(true));
    if (!response.hasItem() || response.item().isEmpty()) {
      return Optional.empty();
    }
    Map<String, AttributeValue> item = response.item();
    String slug = str(item, "course");
    String courseName = str(item, "courseName");
    String date = str(item, "date");
    String createdAt = str(item, "createdAt");
    AttributeValue consent = item.get("whatsappConsent");
    LocalDate parsedDate = parseDate(date);
    Booking booking = new Booking(
        bookingId,
        slug,
        courseName != null ? courseName : bookingProps.courseName(slug),
        str(item, "name"),
        str(item, "phone"),
        str(item, "email"),
        parsedDate,
        consent != null && Boolean.TRUE.equals(consent.bool()),
        parseInstant(createdAt));
    if (parsedDate == null) {
      throw new InvalidBookingException(booking, date == null
          ? "The booking has no date"
          : "The booking date '" + date + "' is not valid; expected YYYY-MM-DD");
    }
    return Optional.of(booking);
  }

  /** Null when the date is missing or unreadable. */
  private static LocalDate parseDate(String value) {
    try {
      return value == null ? null : LocalDate.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /** Null when unreadable: no notification shows when the booking was made, so it must not stop one. */
  private static Instant parseInstant(String value) {
    try {
      return value == null ? null : Instant.parse(value);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  private static String str(Map<String, AttributeValue> item, String name) {
    AttributeValue value = item.get(name);
    return value == null ? null : value.s();
  }
}
