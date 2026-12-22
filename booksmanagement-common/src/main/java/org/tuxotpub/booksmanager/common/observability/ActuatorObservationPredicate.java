package org.tuxotpub.booksmanager.common.observability;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationPredicate;
import org.springframework.http.server.observation.ServerRequestObservationContext;

/**
 * Leaves the actuator's HTTP requests (health checks of Docker and the Kubernetes probes every few
 * seconds) out of the observations: no spans and no {@code http.server.request.duration} metrics
 * for them, so traces and request metrics show only API traffic. Registered by {@code
 * BooksManagementAutoConfiguration} with the actuator's base path ({@code
 * management.endpoints.web.base-path}).
 */
public class ActuatorObservationPredicate implements ObservationPredicate {

  private final String basePath;

  /** Creates a predicate for the actuator endpoints below {@code basePath}. */
  public ActuatorObservationPredicate(String basePath) {
    this.basePath = basePath.endsWith("/") ? basePath : basePath + "/";
  }

  @Override
  public boolean test(String name, Observation.Context context) {
    if (context instanceof ServerRequestObservationContext server) {
      String uri = server.getCarrier().getRequestURI();
      return !(uri.startsWith(basePath)
          || uri.equals(basePath.substring(0, basePath.length() - 1)));
    }
    return true;
  }
}
