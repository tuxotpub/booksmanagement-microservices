package org.tuxotpub.booksmanager.common.autoconfigure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.tuxotpub.booksmanager.common.datasource.ReadReplicaProperties;

/** The routing itself is tested in both services ({@code *ReadReplicaIntegrationTest}). */
class ReadReplicaAutoConfigurationTest {

  private final ApplicationContextRunner context =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(ReadReplicaAutoConfiguration.class));

  @Test
  void isOffByDefault() {
    context.run(
        started -> assertThat(started).doesNotHaveBean(ReadReplicaAutoConfiguration.class));
  }

  @Test
  void rejectsMissingUrl() {
    new ApplicationContextRunner()
        .withUserConfiguration(PropertiesOnly.class)
        .withPropertyValues("booksmanager.datasource.replica.url=")
        .run(
            started ->
                assertThat(started)
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("booksmanager.datasource.replica"));
  }

  @EnableConfigurationProperties(ReadReplicaProperties.class)
  static class PropertiesOnly {}
}
