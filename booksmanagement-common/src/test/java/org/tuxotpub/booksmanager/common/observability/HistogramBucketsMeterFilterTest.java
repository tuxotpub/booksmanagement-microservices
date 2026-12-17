package org.tuxotpub.booksmanager.common.observability;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HistogramBucketsMeterFilterTest {

    private final MeterRegistry registry = new SimpleMeterRegistry();

    @BeforeEach
    void addFilter() {
        registry.config().meterFilter(new HistogramBucketsMeterFilter());
    }

    @Test
    void configure_givesTimersBucketsFrom5MillisecondsTo10Seconds() {
        Timer timer = registry.timer("http.server.request.duration");

        CountAtBucket[] buckets = timer.takeSnapshot().histogramCounts();

        assertThat(buckets).hasSize(14);
        assertThat(buckets[0].bucket(TimeUnit.MILLISECONDS)).isEqualTo(5);
        assertThat(buckets[13].bucket(TimeUnit.SECONDS)).isEqualTo(10);
    }

    @Test
    void configure_givesSummariesPlainBoundaries() {
        DistributionSummary summary = registry.summary("payload.size");

        CountAtBucket[] buckets = summary.takeSnapshot().histogramCounts();

        assertThat(buckets).hasSize(14);
        assertThat(buckets[0].bucket()).isEqualTo(5);
        assertThat(buckets[13].bucket()).isEqualTo(10_000);
    }

    @Test
    void configure_keepsConfiguredBuckets() {
        Timer timer = Timer.builder("custom").serviceLevelObjectives(Duration.ofSeconds(1)).register(registry);

        assertThat(timer.takeSnapshot().histogramCounts()).hasSize(1);
    }
}
