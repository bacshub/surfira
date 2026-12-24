package com.surfira.notification;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.config.StaffProperties;
import com.surfira.notification.config.WorkerProperties;
import com.surfira.notification.core.SenderRegistry;
import com.surfira.notification.handler.SqsNotificationHandler;
import com.surfira.notification.model.Channel;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** Starts the real Spring context with application.yml: every bean wires and every setting validates. */
@SpringBootTest(properties = {
    "surfira.email.from-address=bookings@surfira.test",
    "SURFIRA_STAFF_EMAIL=staff@surfira.test",
    "surfira.whatsapp.api-version=v21.0",
    "surfira.whatsapp.phone-number-id=12345"})
class NotificationWorkerApplicationTest {

  @Autowired
  private SqsNotificationHandler handler;

  @Autowired
  private SenderRegistry senders;

  @Autowired
  private WorkerProperties worker;

  @Autowired
  private StaffProperties staff;

  @Test
  void contextStartsWithBothChannelsAndTheRetrySettings() {
    assertThat(handler).isNotNull();
    assertThat(senders.forChannel(Channel.EMAIL).channel()).isEqualTo(Channel.EMAIL);
    assertThat(senders.forChannel(Channel.WHATSAPP).channel()).isEqualTo(Channel.WHATSAPP);
    assertThat(worker.maxAttempts()).isEqualTo(4);
    assertThat(worker.backoffBase()).isEqualTo(Duration.ofSeconds(5));
    assertThat(staff.staffWhatsapp()).extracting(StaffProperties.StaffWhatsApp::number)
        .containsExactly("+919004106620", "+919632189321");
  }
}
