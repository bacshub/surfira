package com.surfira.notification.whatsapp;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import com.surfira.notification.TestData;
import com.surfira.notification.whatsapp.dto.SendMessageRequest;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the client against a local HTTP server standing in for graph.facebook.com. */
class WhatsAppCloudClientTest {

  private HttpServer server;
  private final AtomicReference<String> requestBody = new AtomicReference<>();
  private final AtomicReference<String> authorization = new AtomicReference<>();
  private final AtomicReference<String> path = new AtomicReference<>();
  private volatile int status = 200;
  private volatile String responseBody = "";
  private volatile long delayMillis = 0;
  private volatile long bodyDelayMillis = 0;

  private final SendMessageRequest request = SendMessageRequest.template("919632189321", "booking_alert_staff", "en",
      List.of("BK-20270112-7F3K", "3 Day Basic Surfing Course"));

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", exchange -> {
      path.set(exchange.getRequestURI().getPath());
      authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
      requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
      try {
        Thread.sleep(delayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, bytes.length);
      exchange.getResponseBody().flush();
      try {
        Thread.sleep(bodyDelayMillis);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      exchange.getResponseBody().write(bytes);
      exchange.close();
    });
    server.start();
  }

  @AfterEach
  void stopServer() {
    server.stop(0);
  }

  private WhatsAppCloudClient client(Duration readTimeout) {
    URI base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    return new WhatsAppCloudClient(TestData.whatsApp(base, readTimeout));
  }

  @Test
  void sendsTheTemplateMessageAndReadsTheMessageId() {
    responseBody = """
        {"messaging_product":"whatsapp","contacts":[{"input":"919632189321","wa_id":"919632189321"}],
         "messages":[{"id":"wamid.HBgM123"}]}""";

    WhatsAppResponse response = client(Duration.ofSeconds(5)).send(request, "token-1");

    assertThat(response).isEqualTo(new WhatsAppResponse.Accepted("wamid.HBgM123"));
    assertThat(path.get()).isEqualTo("/v21.0/12345/messages");
    assertThat(authorization.get()).isEqualTo("Bearer token-1");
    assertThat(requestBody.get())
        .contains("\"messaging_product\":\"whatsapp\"", "\"recipient_type\":\"individual\"", "\"to\":\"919632189321\"")
        .contains("\"type\":\"template\"", "\"name\":\"booking_alert_staff\"", "\"code\":\"en\"")
        .contains("{\"type\":\"text\",\"text\":\"BK-20270112-7F3K\"}");
    assertThat(requestBody.get().indexOf("BK-20270112-7F3K"))
        .isLessThan(requestBody.get().indexOf("3 Day Basic Surfing Course"));
  }

  @Test
  void readsMetaErrorCodeFromAnErrorResponse() {
    status = 404;
    responseBody = """
        {"error":{"message":"(#132001) Template name does not exist in the translation","type":"OAuthException",
         "code":132001,"fbtrace_id":"A1b2C3"}}""";

    WhatsAppResponse response = client(Duration.ofSeconds(5)).send(request, "token-1");

    assertThat(response).isEqualTo(new WhatsAppResponse.Rejected(404, 132001,
        "(#132001) Template name does not exist in the translation"));
  }

  @Test
  void keepsTheRawBodyWhenTheErrorIsNotJson() {
    status = 502;
    responseBody = "Bad gateway";

    assertThat(client(Duration.ofSeconds(5)).send(request, "token-1"))
        .isEqualTo(new WhatsAppResponse.Rejected(502, null, "Bad gateway"));
  }

  @Test
  void slowResponseIsATransportError() {
    delayMillis = 1500;

    assertThat(client(Duration.ofMillis(300)).send(request, "token-1"))
        .isInstanceOf(WhatsAppResponse.TransportError.class);
  }

  @Test
  void replyThatStallsAfterItsHeadersIsATransportError() {
    responseBody = "{}";
    bodyDelayMillis = 1500;

    assertThat(client(Duration.ofMillis(300)).send(request, "token-1"))
        .isInstanceOf(WhatsAppResponse.TransportError.class);
  }

  @Test
  void acceptedReplyWithoutAMessageIdIsStillAccepted() {
    responseBody = "not json";

    assertThat(client(Duration.ofSeconds(5)).send(request, "token-1"))
        .isEqualTo(new WhatsAppResponse.Accepted("unknown"));
  }

  @Test
  void serverThatCannotBeReachedIsATransportError() {
    var unreachable = client(Duration.ofSeconds(5));
    server.stop(0);

    assertThat(unreachable.send(request, "token-1")).isInstanceOf(WhatsAppResponse.TransportError.class);
  }
}
