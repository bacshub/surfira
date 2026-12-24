package com.surfira.notification;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Spring Boot application for the notification worker. In AWS it is started by
 * {@link com.surfira.notification.handler.LambdaHandler}; {@link #main} is only for local runs.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class NotificationWorkerApplication {

  public static void main(String[] args) {
    SpringApplication.run(NotificationWorkerApplication.class, args);
  }
}
