package com.surfira.notification.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Email settings ({@code surfira.email}). The sender address may be blank only while email is switched off. */
@Validated
@ConfigurationProperties("surfira.email")
public record EmailProperties(
    boolean enabled,
    @Email String fromAddress,
    @NotBlank String fromName,
    @NotBlank(message = "is not set: set SURFIRA_STAFF_EMAIL") @Email String replyTo,
    @NotBlank(message = "is not set: set SURFIRA_STAFF_EMAIL") @Email String staffInbox,
    @NotBlank String configurationSet,
    @NotEmpty Map<String, @Valid EmailTemplate> templates) {

  @AssertTrue(message = "surfira.email.from-address is not set: set SURFIRA_EMAIL_FROM_ADDRESS")
  boolean isFromAddressSet() {
    return !enabled || (fromAddress != null && !fromAddress.isBlank());
  }

  @AssertTrue(message = "surfira.email.templates needs customer-ack and staff-alert")
  boolean isTemplatesComplete() {
    return templates != null && templates.containsKey("customer-ack") && templates.containsKey("staff-alert");
  }

  /** @param subject may contain {bookingId}, {course}, {date} and {name} */
  public record EmailTemplate(@NotBlank String subject) {}
}
