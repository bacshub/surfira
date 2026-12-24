package com.surfira.notification.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.TestData;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class BackoffPolicyTest {

  private final BackoffPolicy backoff = new BackoffPolicy(TestData.worker());

  @Test
  void retriesAfter5Then10Then20Seconds() {
    assertThat(backoff.delayAfter(1)).isEqualTo(Duration.ofSeconds(5));
    assertThat(backoff.delayAfter(2)).isEqualTo(Duration.ofSeconds(10));
    assertThat(backoff.delayAfter(3)).isEqualTo(Duration.ofSeconds(20));
  }

  @Test
  void delayIsCappedAtTheMaximum() {
    assertThat(backoff.delayAfter(4)).isEqualTo(Duration.ofSeconds(30));
    assertThat(backoff.delayAfter(40)).isEqualTo(Duration.ofSeconds(30));
  }

  @Test
  void delayIsAtLeastOneSecond() {
    assertThat(backoff.delayAfter(0)).isEqualTo(Duration.ofSeconds(5));
  }
}
