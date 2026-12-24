package com.surfira.notification.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;

/**
 * Reads secrets from AWS Secrets Manager and caches each one for 15 minutes, so a rotated
 * secret is picked up without a redeploy. The secret value is the plain string (for example
 * the WhatsApp access token), not JSON.
 */
@Component
public class SecretsProvider {

  static final Duration TTL = Duration.ofMinutes(15);

  private final SecretsManagerClient client;
  private final Clock clock;
  private final Map<String, Cached> cache = new ConcurrentHashMap<>();

  public SecretsProvider(SecretsManagerClient client, Clock clock) {
    this.client = client;
    this.clock = clock;
  }

  /** The secret's value; reads Secrets Manager when it is not cached or the cache is older than 15 minutes. */
  public String get(String name) {
    Instant now = clock.instant();
    Cached cached = cache.get(name);
    if (cached != null && now.isBefore(cached.expiresAt())) {
      return cached.value();
    }
    String value = client.getSecretValue(r -> r.secretId(name)).secretString();
    cache.put(name, new Cached(value, now.plus(TTL)));
    return value;
  }

  /** Forgets the cached value, so the next {@link #get} reads it again. */
  public void invalidate(String name) {
    cache.remove(name);
  }

  private record Cached(String value, Instant expiresAt) {}
}
