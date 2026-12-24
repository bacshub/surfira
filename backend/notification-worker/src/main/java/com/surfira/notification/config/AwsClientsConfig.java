package com.surfira.notification.config;

import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.awscore.client.builder.AwsClientBuilder;
import software.amazon.awssdk.awscore.client.builder.AwsSyncClientBuilder;
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * AWS SDK clients, sharing one lightweight HTTP client. Every call has a total time limit, so
 * one message always finishes within the Lambda timeout.
 */
@Configuration(proxyBeanMethods = false)
public class AwsClientsConfig {

  @Bean
  SdkHttpClient awsHttpClient() {
    return UrlConnectionHttpClient.builder()
        .connectionTimeout(Duration.ofSeconds(2))
        .socketTimeout(Duration.ofSeconds(10))
        .build();
  }

  /** No SDK retries: the worker already retries, and a hidden retry could send the same email twice. */
  @Bean
  SesV2Client sesV2Client(AwsProperties aws, SdkHttpClient http) {
    var limits = ClientOverrideConfiguration.builder()
        .apiCallTimeout(aws.emailTimeout())
        .retryStrategy(AwsRetryStrategy.doNotRetry())
        .build();
    return configure(SesV2Client.builder(), aws, http, limits).build();
  }

  @Bean
  DynamoDbClient dynamoDbClient(AwsProperties aws, SdkHttpClient http) {
    return configure(DynamoDbClient.builder(), aws, http, callLimits(aws)).build();
  }

  @Bean
  SqsClient sqsClient(AwsProperties aws, SdkHttpClient http) {
    return configure(SqsClient.builder(), aws, http, callLimits(aws)).build();
  }

  @Bean
  SecretsManagerClient secretsManagerClient(AwsProperties aws, SdkHttpClient http) {
    return configure(SecretsManagerClient.builder(), aws, http, callLimits(aws)).build();
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  /** One try gets half the total time, so a stuck connection still leaves time for a second try. */
  private static ClientOverrideConfiguration callLimits(AwsProperties aws) {
    return ClientOverrideConfiguration.builder()
        .apiCallTimeout(aws.callTimeout())
        .apiCallAttemptTimeout(aws.callTimeout().dividedBy(2))
        .build();
  }

  private static <B extends AwsClientBuilder<B, ?> & AwsSyncClientBuilder<B, ?>> B configure(B builder,
      AwsProperties aws, SdkHttpClient http, ClientOverrideConfiguration limits) {
    builder.region(Region.of(aws.region())).httpClient(http).overrideConfiguration(limits);
    if (aws.endpointOverride() != null) {
      builder.endpointOverride(aws.endpointOverride());
    }
    return builder;
  }
}
