package com.surfira.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Staff WhatsApp numbers that receive booking alerts ({@code surfira.staff-whatsapp}). */
@Validated
@ConfigurationProperties("surfira")
public record StaffProperties(@NotEmpty List<@Valid StaffWhatsApp> staffWhatsapp) {

  @AssertTrue(message = "surfira.staff-whatsapp has the same key twice, so the second person would never get a message")
  boolean isKeysUnique() {
    return staffWhatsapp == null
        || staffWhatsapp.stream().map(StaffWhatsApp::key).distinct().count() == staffWhatsapp.size();
  }

  /** @param number E.164, for example {@code +919004106620} */
  public record StaffWhatsApp(
      @NotBlank String key,
      @NotBlank String name,
      @NotBlank @Pattern(regexp = "\\+[1-9]\\d{7,14}", message = "must look like +919004106620") String number) {}
}
