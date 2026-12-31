package com.surfira.booking;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2HTTPResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.sqs.SqsClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code POST /bookings}. Answers 201 with the booking ID, 400 with a message per field, or 503.
 * After a 503 the form can send the same request again: a booking is saved only once, and the
 * worker skips a notification it has already sent.
 */
public class BookingHandler implements RequestHandler<APIGatewayV2HTTPEvent, APIGatewayV2HTTPResponse> {

  private static final int MAX_BODY = 4_000;
  private static final JsonMapper JSON = JsonMapper.builder()
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
      .build();

  private final BookingValidator validator;
  private final BookingStore store;
  private final NotificationQueue queue;
  private final Consumer<String> log;

  /** Used by Lambda. Needs the environment variables TABLE_NAME and QUEUE_URL. */
  public BookingHandler() {
    SdkHttpClient http = UrlConnectionHttpClient.builder()
        .connectionTimeout(Duration.ofSeconds(1))
        .socketTimeout(Duration.ofSeconds(3))
        .build();
    // The whole request makes at most three AWS calls, which stay within the 15 s Lambda timeout.
    var limits = ClientOverrideConfiguration.builder()
        .apiCallTimeout(Duration.ofSeconds(4))
        .apiCallAttemptTimeout(Duration.ofSeconds(2))
        .build();
    this.validator = new BookingValidator(Clock.systemUTC());
    this.store = new BookingStore(
        DynamoDbClient.builder().httpClient(http).overrideConfiguration(limits).build(), setting("TABLE_NAME"));
    this.queue = new NotificationQueue(
        SqsClient.builder().httpClient(http).overrideConfiguration(limits).build(), setting("QUEUE_URL"));
    this.log = System.out::println;
  }

  BookingHandler(BookingValidator validator, BookingStore store, NotificationQueue queue, Consumer<String> log) {
    this.validator = validator;
    this.store = store;
    this.queue = queue;
    this.log = log;
  }

  @Override
  public APIGatewayV2HTTPResponse handleRequest(APIGatewayV2HTTPEvent event, Context context) {
    BookingRequest request = read(event);
    if (request == null) {
      return respond(400, Map.of("message", "The booking could not be read."));
    }
    if (request.website() != null && !request.website().isBlank()) {
      log.accept("booking.bot_ignored");
      return respond(400, Map.of("message", "The booking could not be sent."));
    }
    Booking booking;
    try {
      booking = validator.validate(request);
    } catch (InvalidBookingException e) {
      return respond(400, Map.of("message", "Please check your details.", "errors", e.errors()));
    }
    // Logs carry the booking ID only, never the customer's details.
    try {
      List<Notification> notifications = store.save(booking);
      queue.send(notifications);
      log.accept("booking.received " + booking.bookingId());
      return respond(201, Map.of("bookingId", booking.bookingId()));
    } catch (RuntimeException e) {
      // The CloudWatch alarm "surfira-booking-api-errors" counts lines with this text.
      log.accept("booking.error " + booking.bookingId() + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
      return respond(503, Map.of("message", "We couldn't save your booking. Please try again."));
    }
  }

  private static BookingRequest read(APIGatewayV2HTTPEvent event) {
    String body = event.getBody();
    if (body == null || body.length() > MAX_BODY) {
      return null;
    }
    try {
      if (event.getIsBase64Encoded()) {
        body = new String(Base64.getDecoder().decode(body), StandardCharsets.UTF_8);
      }
      return JSON.readValue(body, BookingRequest.class);
    } catch (JacksonException | IllegalArgumentException e) {
      return null;
    }
  }

  private static APIGatewayV2HTTPResponse respond(int status, Map<String, ?> body) {
    return APIGatewayV2HTTPResponse.builder()
        .withStatusCode(status)
        .withHeaders(Map.of("content-type", "application/json", "cache-control", "no-store"))
        .withBody(JSON.writeValueAsString(body))
        .build();
  }

  private static String setting(String name) {
    String value = System.getenv(name);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(name + " is not set");
    }
    return value;
  }
}
