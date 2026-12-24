package com.surfira.notification.config;

import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * AWS settings ({@code surfira.aws}).
 *
 * @param callTimeout longest a DynamoDB, SQS or Secrets Manager call may take, including the SDK's own retries
 * @param emailTimeout longest an SES call may take; it is tried only once, because the worker does the retries
 * @param endpointOverride optional, for LocalStack in tests; leave empty in AWS
 */
@Validated
@ConfigurationProperties("surfira.aws")
public record AwsProperties(
    @NotBlank String region,
    @DefaultValue("4s") @DurationMin(seconds = 1) Duration callTimeout,
    @DefaultValue("10s") @DurationMin(seconds = 1) Duration emailTimeout,
    URI endpointOverride) {}
