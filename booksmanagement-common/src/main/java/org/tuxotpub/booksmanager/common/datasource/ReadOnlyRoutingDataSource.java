package org.tuxotpub.booksmanager.common.datasource;

import java.util.Map;
import javax.sql.DataSource;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * The database of a read-only transaction: the replica for anonymous readers, the primary for
 * signed-in users. The replica lags behind a little, and only signed-in users change data: they
 * would miss their own change when a list is read again right after it.
 */
public class ReadOnlyRoutingDataSource extends AbstractRoutingDataSource {

  private enum Target {
    PRIMARY,
    REPLICA
  }

  private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();

  /** Routes between the two pools. */
  public ReadOnlyRoutingDataSource(DataSource primary, DataSource replica) {
    setTargetDataSources(Map.of(Target.PRIMARY, primary, Target.REPLICA, replica));
    afterPropertiesSet();
  }

  @Override
  protected Object determineCurrentLookupKey() {
    boolean signedIn =
        trustResolver.isAuthenticated(SecurityContextHolder.getContext().getAuthentication());
    return signedIn ? Target.PRIMARY : Target.REPLICA;
  }
}
