package com.surfira.notification.repository;

import static com.surfira.notification.repository.TableKeys.s;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import com.surfira.notification.config.BookingProperties;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;

class DynamoDbBookingRepositoryTest {

  private final DynamoDbClient dynamoDb = mock(DynamoDbClient.class);
  private final DynamoDbBookingRepository repository = new DynamoDbBookingRepository(dynamoDb, TestData.worker(),
      new BookingProperties(Map.of("3-day-basic", "3 Day Basic Surfing Course")));

  /** Stores a valid booking with one attribute changed, or removed when {@code value} is null. */
  @SuppressWarnings("unchecked")
  private void stored(String attribute, String value) {
    Map<String, AttributeValue> item = new HashMap<>(Map.of("course", s("3-day-basic"), "name", s("Asha Rao"),
        "phone", s("+919876543210"), "email", s("asha@example.com"), "date", s("2027-01-12"),
        "createdAt", s("2027-01-10T04:00:00Z")));
    if (value == null) {
      item.remove(attribute);
    } else {
      item.put(attribute, s(value));
    }
    when(dynamoDb.getItem(any(Consumer.class))).thenReturn(GetItemResponse.builder().item(item).build());
  }

  private InvalidBookingException findFails() {
    return catchThrowableOfType(InvalidBookingException.class, () -> repository.find(TestData.BOOKING_ID));
  }

  @Test
  void readsAValidBooking() {
    stored("name", "Asha Rao");

    var booking = repository.find(TestData.BOOKING_ID).orElseThrow();
    assertThat(booking.date()).isEqualTo(LocalDate.of(2027, 1, 12));
    assertThat(booking.courseName()).isEqualTo("3 Day Basic Surfing Course");
    assertThat(booking.whatsappConsent()).isFalse();
  }

  @Test
  void unreadableDateIsInvalidButKeepsTheCustomerDetails() {
    stored("date", "12/01/2027");

    InvalidBookingException e = findFails();
    assertThat(e).hasMessage("The booking date '12/01/2027' is not valid; expected YYYY-MM-DD");
    assertThat(e.booking().customerName()).isEqualTo("Asha Rao");
    assertThat(e.booking().phoneE164()).isEqualTo("+919876543210");
    assertThat(e.booking().date()).isNull();
  }

  @Test
  void missingDateIsInvalid() {
    stored("date", null);

    assertThat(findFails()).hasMessage("The booking has no date");
  }

  @Test
  void unreadableCreationTimeDoesNotStopTheBooking() {
    stored("createdAt", "yesterday");

    assertThat(repository.find(TestData.BOOKING_ID)).isPresent();
  }
}
