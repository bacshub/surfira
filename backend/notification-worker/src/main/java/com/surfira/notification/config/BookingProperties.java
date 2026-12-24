package com.surfira.notification.config;

import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Course names by slug ({@code surfira.booking.courses}), used when a booking has no course name. */
@ConfigurationProperties("surfira.booking")
public record BookingProperties(Map<String, String> courses) {

  public BookingProperties {
    courses = courses == null ? Map.of() : Map.copyOf(courses);
  }

  /** The course's display name, or the slug itself when it is not configured. */
  public String courseName(String slug) {
    return slug == null ? null : courses.getOrDefault(slug, slug);
  }
}
