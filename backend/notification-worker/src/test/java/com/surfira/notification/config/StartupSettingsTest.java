package com.surfira.notification.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.surfira.notification.TestData;
import com.surfira.notification.config.EmailProperties.EmailTemplate;
import com.surfira.notification.config.WhatsAppProperties.WaTemplate;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** The worker starts only with usable settings. Loads the real application.yml. */
class StartupSettingsTest {

  @Configuration(proxyBeanMethods = false)
  @ConfigurationPropertiesScan
  static class Settings {}

  private final ApplicationContextRunner noVariables = new ApplicationContextRunner()
      .withInitializer(new ConfigDataApplicationContextInitializer())
      .withUserConfiguration(Settings.class, ChannelSettingsCheck.class);

  private final ApplicationContextRunner complete = noVariables.withPropertyValues(
      "SURFIRA_EMAIL_FROM_ADDRESS=bookings@surfira.test",
      "SURFIRA_STAFF_EMAIL=staff@surfira.test",
      "WHATSAPP_API_VERSION=v23.0",
      "WHATSAPP_PHONE_NUMBER_ID=123456789");

  @Test
  void startsWithAllVariablesSet() {
    complete.run(context -> assertThat(context).hasNotFailed());
  }

  @ParameterizedTest
  @CsvSource({
      "SURFIRA_EMAIL_FROM_ADDRESS",
      "SURFIRA_STAFF_EMAIL",
      "WHATSAPP_API_VERSION",
      "WHATSAPP_PHONE_NUMBER_ID"})
  void refusesToStartWithoutARequiredVariableAndNamesIt(String variable) {
    complete.withPropertyValues(variable + "=")
        .run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining(variable));
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "surfira.worker.lease                 | 60",
      "surfira.worker.lease                 | 30s",
      "surfira.worker.max-attempts          | 0",
      "surfira.worker.max-attempts          | 10",
      "surfira.worker.backoff-base          | 0s",
      "surfira.worker.backoff-base          | -5s",
      "surfira.worker.backoff-base          | 1m",
      "surfira.worker.alert-retry-delay     | 13h",
      "surfira.aws.call-timeout             | 0s",
      "surfira.aws.email-timeout            | 10",
      "surfira.email.from-address           | not-an-address",
      "surfira.whatsapp.api-version         | v-not-set",
      "surfira.whatsapp.phone-number-id     | not-set",
      "surfira.whatsapp.phone-number-id     | +919004106620",
      "surfira.whatsapp.api-base-url        | http://graph.facebook.com",
      "surfira.whatsapp.read-timeout        | 0s",
      "surfira.contact.main-phone           | ''"})
  void refusesToStartWithAnInvalidValue(String setting, String value) {
    complete.withPropertyValues(setting + "=" + value).run(context -> assertThat(context).hasFailed());
  }

  @Test
  void whatsAppSettingsAreNotNeededWhileWhatsAppIsOff() {
    complete.withPropertyValues("surfira.whatsapp.enabled=false", "WHATSAPP_API_VERSION=", "WHATSAPP_PHONE_NUMBER_ID=")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void whatsAppOnWithEmailOffIsRefusedBecauseNobodyWouldHearOfAFailure() {
    complete.withPropertyValues("surfira.email.enabled=false")
        .run(context -> assertThat(context).getFailure().rootCause()
            .hasMessageContaining("surfira.email.enabled is false"));
  }

  @Test
  void emailCanRunWithWhatsAppOff() {
    complete.withPropertyValues("surfira.whatsapp.enabled=false")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void devProfileStartsWithoutAnyVariables() {
    noVariables.withPropertyValues("spring.profiles.active=dev")
        .run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void staffMemberWithoutANumberIsRefused() {
    assertThat(problems(new StaffProperties(List.of(new StaffProperties.StaffWhatsApp("karthik", "Karthik", null)))))
        .isNotEmpty();
  }

  @Test
  void twoStaffMembersWithTheSameKeyAreRefused() {
    assertThat(problems(new StaffProperties(List.of(
        new StaffProperties.StaffWhatsApp("surfira", "SURFIRA", "+919004106620"),
        new StaffProperties.StaffWhatsApp("surfira", "Karthik", "+919632189321")))))
        .singleElement().asString().contains("same key twice");
  }

  @Test
  void missingTemplatesAreRefused() {
    var email = new EmailProperties(true, "bookings@surfira.test", "SURFIRA", "staff@surfira.test",
        "staff@surfira.test", "set", Map.of("staff-alert", new EmailTemplate("New booking")));
    var whatsApp = new WhatsAppProperties(true, URI.create("https://graph.test"), "v23.0", "12345", "secret",
        Duration.ofSeconds(2), Duration.ofSeconds(5), Map.of("customer", new WaTemplate("booking_received", "en")));

    assertThat(problems(email)).containsExactly("surfira.email.templates needs customer-ack and staff-alert");
    assertThat(problems(whatsApp)).containsExactly("surfira.whatsapp.templates needs customer and staff");
    assertThat(problems(TestData.email(true))).isEmpty();
  }

  private static List<String> problems(Object settings) {
    try (var factory = Validation.buildDefaultValidatorFactory()) {
      return factory.getValidator().validate(settings).stream().map(ConstraintViolation::getMessage).toList();
    }
  }
}
