package com.surfira.notification.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.ApiCallTimeoutException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

/** Time limits and SDK retries, against a local server that fails or never answers. */
class AwsClientsConfigTest {

  private final AwsClientsConfig config = new AwsClientsConfig();
  private final AtomicInteger requests = new AtomicInteger();
  private final CountDownLatch release = new CountDownLatch(1);
  private final ExecutorService threads = Executors.newCachedThreadPool();
  private volatile boolean hang;
  private HttpServer server;

  @BeforeAll
  static void credentials() {
    System.setProperty("aws.accessKeyId", "test");
    System.setProperty("aws.secretAccessKey", "test");
  }

  @AfterAll
  static void clearCredentials() {
    System.clearProperty("aws.accessKeyId");
    System.clearProperty("aws.secretAccessKey");
  }

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(threads);
    server.createContext("/", exchange -> {
      requests.incrementAndGet();
      if (hang) {
        try {
          release.await();
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    server.start();
  }

  @AfterEach
  void stop() {
    release.countDown();
    server.stop(0);
    threads.shutdownNow();
  }

  private AwsProperties props() {
    return new AwsProperties("ap-south-1", Duration.ofMillis(1600), Duration.ofMillis(800),
        URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
  }

  private ThrowingCallable sendEmail() {
    var ses = config.sesV2Client(props(), config.awsHttpClient());
    return () -> ses.sendEmail(r -> r.fromEmailAddress("a@example.com"));
  }

  private ThrowingCallable getItem() {
    var db = config.dynamoDbClient(props(), config.awsHttpClient());
    return () -> db.getItem(r -> r.tableName("t").key(Map.of("PK", AttributeValue.fromS("x"))));
  }

  @Test
  void emailIsNotRetriedByTheSdk() {
    assertThatThrownBy(sendEmail()).isInstanceOf(SesV2Exception.class);

    assertThat(requests).hasValue(1);
  }

  @Test
  void emailStopsAtItsTimeLimit() {
    hang = true;
    ThrowingCallable call = sendEmail();  // creating the client is slow and is not part of the limit
    long start = System.nanoTime();

    assertThatThrownBy(call).isInstanceOf(ApiCallTimeoutException.class);

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    assertThat(requests).hasValue(1);
  }

  @Test
  void stuckDatabaseCallIsTriedAgainWithinTheTotalTimeLimit() {
    hang = true;
    ThrowingCallable call = getItem();  // creating the client is slow and is not part of the limit
    long start = System.nanoTime();

    assertThatThrownBy(call).isInstanceOf(SdkClientException.class);

    assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(5));
    assertThat(requests.get()).isGreaterThanOrEqualTo(2);
  }
}
