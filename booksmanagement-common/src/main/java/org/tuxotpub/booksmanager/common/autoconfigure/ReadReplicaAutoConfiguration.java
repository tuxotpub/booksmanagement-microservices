package org.tuxotpub.booksmanager.common.autoconfigure;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.tuxotpub.booksmanager.common.datasource.ReadOnlyRoutingDataSource;
import org.tuxotpub.booksmanager.common.datasource.ReadReplicaProperties;

/**
 * Read replica, if {@code booksmanager.datasource.replica.enabled} is true (else Boot's single
 * {@code DataSource} stays). {@code @Transactional(readOnly = true)} uses {@link
 * ReadOnlyRoutingDataSource}, every other transaction the primary, as do Flyway and the SQL init.
 *
 * <p>In code, because Boot configures one {@code DataSource} only, and its {@code
 * spring.datasource.connection-fetch=lazy} can't set a read-only one.
 */
@AutoConfiguration(before = DataSourceAutoConfiguration.class)
@ConditionalOnBooleanProperty("booksmanager.datasource.replica.enabled")
@EnableConfigurationProperties({DataSourceProperties.class, ReadReplicaProperties.class})
public class ReadReplicaAutoConfiguration {

  /** Pool of the primary, set up by {@code spring.datasource.*} like Boot's own. */
  @Bean(defaultCandidate = false)
  @ConfigurationProperties("spring.datasource.hikari")
  public HikariDataSource primaryDataSource(DataSourceProperties properties) {
    return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
  }

  /** Pool of the replica: a copy of the primary's settings with its own URL and size. */
  @Bean(defaultCandidate = false)
  public HikariDataSource replicaDataSource(
      @Qualifier("primaryDataSource") HikariDataSource primary, ReadReplicaProperties properties) {
    HikariDataSource replica = new HikariDataSource();
    primary.copyStateTo(replica);
    replica.setPoolName("read-replica");
    replica.setJdbcUrl(properties.url());
    replica.setMaximumPoolSize(properties.maximumPoolSize());
    replica.setMaxLifetime(properties.maxLifetime().toMillis());
    return replica;
  }

  /**
   * The application's {@code DataSource}. Lazy: it takes a connection for the first statement, when
   * it is known whether the transaction is read-only.
   */
  @Bean
  public LazyConnectionDataSourceProxy dataSource(
      @Qualifier("primaryDataSource") DataSource primary,
      @Qualifier("replicaDataSource") DataSource replica) {
    LazyConnectionDataSourceProxy proxy = new LazyConnectionDataSourceProxy(primary);
    proxy.setReadOnlyDataSource(new ReadOnlyRoutingDataSource(primary, replica));
    return proxy;
  }
}
