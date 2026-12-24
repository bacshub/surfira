package com.surfira.notification.support;

import com.surfira.notification.model.Channel;
import java.io.PrintStream;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes metrics in CloudWatch embedded metric format (one JSON line on stdout per metric),
 * namespace {@code Surfira/Notifications}. CloudWatch turns these log lines into metrics.
 */
@Component
public class NotificationMetrics {

  static final String NAMESPACE = "Surfira/Notifications";
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final PrintStream out;
  private final Clock clock;

  @Autowired
  public NotificationMetrics(Clock clock) {
    this(System.out, clock);
  }

  /** For tests: writes metric lines to {@code out}. */
  public NotificationMetrics(PrintStream out, Clock clock) {
    this.out = out;
    this.clock = clock;
  }

  public void sent(Channel channel, String template) {
    count("Sent", dims("Channel", channel.name(), "Template", template));
  }

  /** The attempt number is in the log line, not here: each extra dimension value is a separate, paid metric. */
  public void retried(Channel channel, String errorCode) {
    count("Retried", dims("Channel", channel.name(), "ErrorCode", errorCode));
  }

  /** A notification not sent because its channel is switched off. */
  public void skipped(Channel channel) {
    count("Skipped", dims("Channel", channel.name()));
  }

  /** @param kind {@code Permanent} or {@code Exhausted} */
  public void failed(Channel channel, String kind) {
    count("Failed", dims("Channel", channel.name(), "Kind", kind));
  }

  public void alertSent(Channel channel) {
    count("AlertSent", dims("Channel", channel.name()));
  }

  /** Needs a CloudWatch alarm (set up in Phase 2): when the alert email itself can't be sent, nobody else is told. */
  public void alertFailed() {
    count("AlertFailed", Map.of());
  }

  public void unreadable() {
    count("Unreadable", Map.of());
  }

  public void providerLatency(Channel channel, long millis) {
    emit("ProviderLatency", "Milliseconds", millis, dims("Channel", channel.name()));
  }

  private void count(String metric, Map<String, String> dimensions) {
    emit(metric, "Count", 1, dimensions);
  }

  private void emit(String metric, String unit, double value, Map<String, String> dimensions) {
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("_aws", Map.of(
        "Timestamp", clock.millis(),
        "CloudWatchMetrics", List.of(Map.of(
            "Namespace", NAMESPACE,
            "Dimensions", List.of(List.copyOf(dimensions.keySet())),
            "Metrics", List.of(Map.of("Name", metric, "Unit", unit))))));
    line.putAll(dimensions);
    line.put(metric, value);
    out.println(JSON.writeValueAsString(line));
  }

  private static Map<String, String> dims(String... keyValues) {
    Map<String, String> map = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      map.put(keyValues[i], keyValues[i + 1] == null ? "none" : keyValues[i + 1]);
    }
    return map;
  }
}
