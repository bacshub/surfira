package com.surfira.notification.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** SURFIRA contact details shown in customer emails ({@code surfira.contact}). */
@Validated
@ConfigurationProperties("surfira.contact")
public record ContactProperties(@NotBlank String mainPhone, @NotBlank String whatsapp, @NotBlank String location) {}
