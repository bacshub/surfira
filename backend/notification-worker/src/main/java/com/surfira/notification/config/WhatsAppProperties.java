package com.surfira.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * WhatsApp Cloud API settings ({@code surfira.whatsapp}). The API version and phone number ID may
 * be blank only while WhatsApp is switched off.
 */
@Validated
@ConfigurationProperties("surfira.whatsapp")
public record WhatsAppProperties(
    boolean enabled,
    @NotNull URI apiBaseUrl,
    @Pattern(regexp = "|v\\d+\\.\\d+", message = "must look like v23.0") String apiVersion,
    @Pattern(regexp = "|\\d+", message = "must be the numeric ID from Meta, not a phone number") String phoneNumberId,
    @NotBlank String accessTokenSecret,          // Secrets Manager secret name, not the token
    @DefaultValue("2s") @DurationMin(seconds = 1) Duration connectTimeout,
    @DefaultValue("5s") @DurationMin(seconds = 1) Duration readTimeout,
    @NotEmpty Map<String, @Valid WaTemplate> templates) {

  @AssertTrue(message = "surfira.whatsapp.api-version is not set: set WHATSAPP_API_VERSION")
  boolean isApiVersionSet() {
    return !enabled || (apiVersion != null && !apiVersion.isEmpty());
  }

  @AssertTrue(message = "surfira.whatsapp.phone-number-id is not set: set WHATSAPP_PHONE_NUMBER_ID")
  boolean isPhoneNumberIdSet() {
    return !enabled || (phoneNumberId != null && !phoneNumberId.isEmpty());
  }

  @AssertTrue(message = "surfira.whatsapp.api-base-url must start with https://, because the access token is sent to it")
  boolean isApiBaseUrlSecure() {
    return !enabled || apiBaseUrl == null || "https".equalsIgnoreCase(apiBaseUrl.getScheme());
  }

  @AssertTrue(message = "surfira.whatsapp.templates needs customer and staff")
  boolean isTemplatesComplete() {
    return templates != null && templates.containsKey("customer") && templates.containsKey("staff");
  }

  /** Template keys used by the worker: {@code customer} and {@code staff}. */
  public record WaTemplate(@NotBlank String name, @NotBlank String language) {}
}
