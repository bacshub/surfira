package com.surfira.notification.whatsapp;

import com.surfira.notification.config.WhatsAppProperties;
import com.surfira.notification.whatsapp.dto.GraphErrorResponse;
import com.surfira.notification.whatsapp.dto.SendMessageRequest;
import com.surfira.notification.whatsapp.dto.SendMessageResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/**
 * Calls {@code POST {api-base-url}/{api-version}/{phone-number-id}/messages} with the JDK HTTP
 * client: 2 seconds to connect and 5 seconds for the whole call by default. Never throws for HTTP or
 * network errors; it returns a {@link WhatsAppResponse}.
 */
@Component
public class WhatsAppCloudClient {

  private static final Logger log = LoggerFactory.getLogger(WhatsAppCloudClient.class);
  private static final JsonMapper JSON = JsonMapper.builder()
      .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
      .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
      .build();

  private final WhatsAppProperties props;
  private final HttpClient http;

  public WhatsAppCloudClient(WhatsAppProperties props) {
    this.props = props;
    this.http = HttpClient.newBuilder().connectTimeout(props.connectTimeout()).build();
  }

  public WhatsAppResponse send(SendMessageRequest message, String accessToken) {
    HttpRequest request = HttpRequest.newBuilder(messagesUri())
        .header("Authorization", "Bearer " + accessToken)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(message)))
        .build();
    // HttpRequest.timeout() stops counting once the headers arrive, so the whole call is timed here.
    CompletableFuture<HttpResponse<String>> call = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
    try {
      HttpResponse<String> response = call.get(props.readTimeout().toMillis(), TimeUnit.MILLISECONDS);
      if (response.statusCode() / 100 == 2) {
        return new WhatsAppResponse.Accepted(messageId(response.body()));
      }
      return rejected(response.statusCode(), response.body());
    } catch (TimeoutException e) {
      call.cancel(true);
      return new WhatsAppResponse.TransportError("Timed out after " + props.readTimeout().toMillis() + " ms");
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      return new WhatsAppResponse.TransportError(cause.getClass().getSimpleName() + ": " + cause.getMessage());
    } catch (InterruptedException e) {
      call.cancel(true);
      Thread.currentThread().interrupt();
      return new WhatsAppResponse.TransportError("Interrupted");
    }
  }

  URI messagesUri() {
    String base = props.apiBaseUrl().toString().replaceAll("/+$", "");
    return URI.create(base + "/" + props.apiVersion() + "/" + props.phoneNumberId() + "/messages");
  }

  private static String messageId(String body) {
    try {
      SendMessageResponse response = JSON.readValue(body, SendMessageResponse.class);
      if (response.messages() != null && !response.messages().isEmpty() && response.messages().get(0).id() != null) {
        return response.messages().get(0).id();
      }
    } catch (JacksonException e) {
      log.warn("Could not read the WhatsApp message ID from a successful response");
    }
    return "unknown";
  }

  private static WhatsAppResponse rejected(int status, String body) {
    try {
      GraphErrorResponse error = JSON.readValue(body, GraphErrorResponse.class);
      if (error.error() != null) {
        return new WhatsAppResponse.Rejected(status, error.error().code(), error.error().message());
      }
    } catch (JacksonException e) {
      // not JSON: fall through and keep the raw body
    }
    String raw = body == null ? "" : body;
    return new WhatsAppResponse.Rejected(status, null, raw.length() > 300 ? raw.substring(0, 300) : raw);
  }
}
