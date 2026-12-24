package com.surfira.notification.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.surfira.notification.TestData;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;

class SecretsProviderTest {

  private static final String TOKEN = "surfira/whatsapp/access-token";

  private final SecretsManagerClient client = mock(SecretsManagerClient.class);
  private final MovableClock clock = new MovableClock();
  private final SecretsProvider secrets = new SecretsProvider(client, clock);

  @BeforeEach
  @SuppressWarnings("unchecked")
  void secretsManager() {
    when(client.getSecretValue(any(Consumer.class))).thenAnswer(call -> {
      var request = GetSecretValueRequest.builder();
      ((Consumer<GetSecretValueRequest.Builder>) call.getArgument(0)).accept(request);
      String name = request.build().secretId();
      return GetSecretValueResponse.builder().secretString(name + "-value-" + clock.instant().getEpochSecond()).build();
    });
  }

  @SuppressWarnings("unchecked")
  private void readsFromSecretsManager(int times) {
    verify(client, times(times)).getSecretValue(any(Consumer.class));
  }

  @Test
  void readsTheSecretOnceAndThenUsesTheCachedValue() {
    String first = secrets.get(TOKEN);
    clock.advance(Duration.ofMinutes(14));

    assertThat(secrets.get(TOKEN)).isEqualTo(first);
    readsFromSecretsManager(1);
  }

  @Test
  void readsTheSecretAgainAfter15Minutes() {
    String first = secrets.get(TOKEN);
    clock.advance(Duration.ofMinutes(15));

    assertThat(secrets.get(TOKEN)).isNotEqualTo(first);
    readsFromSecretsManager(2);
  }

  @Test
  void invalidateMakesTheNextReadGoToSecretsManager() {
    secrets.get(TOKEN);
    clock.advance(Duration.ofSeconds(1));
    secrets.invalidate(TOKEN);

    secrets.get(TOKEN);

    readsFromSecretsManager(2);
  }

  @Test
  void eachSecretIsCachedSeparately() {
    assertThat(secrets.get(TOKEN)).startsWith(TOKEN);
    assertThat(secrets.get("other")).startsWith("other");
    readsFromSecretsManager(2);
  }

  @Test
  @SuppressWarnings("unchecked")
  void aFailedReadIsNotCached() {
    when(client.getSecretValue(any(Consumer.class)))
        .thenThrow(ResourceNotFoundException.builder().message("no such secret").build())
        .thenReturn(GetSecretValueResponse.builder().secretString("token").build());

    assertThatThrownBy(() -> secrets.get(TOKEN)).isInstanceOf(ResourceNotFoundException.class);
    assertThat(secrets.get(TOKEN)).isEqualTo("token");
  }

  /** A clock the test moves forward. */
  private static final class MovableClock extends Clock {
    private Instant now = TestData.NOW;

    void advance(Duration duration) {
      now = now.plus(duration);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
