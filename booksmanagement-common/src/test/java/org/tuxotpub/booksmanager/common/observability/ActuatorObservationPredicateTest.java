package org.tuxotpub.booksmanager.common.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class ActuatorObservationPredicateTest {

    private final ActuatorObservationPredicate predicate = new ActuatorObservationPredicate("/actuator");

    @Test
    void test_skipsActuatorRequests() {
        assertThat(predicate.test("http.server.requests", request("/actuator/health"))).isFalse();
        assertThat(predicate.test("http.server.requests", request("/actuator"))).isFalse();
    }

    @Test
    void test_keepsApiRequestsAndOtherObservations() {
        assertThat(predicate.test("http.server.requests", request("/api/authors"))).isTrue();
        assertThat(predicate.test("http.server.requests", request("/actuatorish"))).isTrue();
        assertThat(predicate.test("grpc.client", new Observation.Context())).isTrue();
    }

    @Test
    void test_honoursACustomBasePath() {
        ActuatorObservationPredicate custom = new ActuatorObservationPredicate("/manage/");
        assertThat(custom.test("http.server.requests", request("/manage/health"))).isFalse();
        assertThat(custom.test("http.server.requests", request("/actuator/health"))).isTrue();
    }

    private static ServerRequestObservationContext request(String uri) {
        return new ServerRequestObservationContext(new MockHttpServletRequest("GET", uri), new MockHttpServletResponse());
    }
}
