package org.tuxotpub.booksmanager.common.observability;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.config.MeterFilter;
import io.micrometer.core.instrument.distribution.DistributionStatisticConfig;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

/**
 * Gives every timer and distribution summary explicit histogram buckets (OpenTelemetry's default boundaries, for
 * timers in milliseconds: 5 ms to 10 s), unless buckets are configured for it
 * ({@code management.metrics.distribution.*}). Without buckets Micrometer exports an OTLP histogram with a count and a
 * sum only, which has two consequences: {@code histogram_quantile} (the p95 panels) has nothing to compute from, and
 * Fluent Bit's OTLP input rejects it, together with all other metrics of the same push (400). A property can't do it:
 * {@code management.metrics.distribution.slo} knows no {@code all}. Not covered: Micrometer's {@code FunctionTimer}s,
 * which have no distribution configuration and are always exported without buckets; don't register any.
 * Registered by {@code BooksManagementAutoConfiguration}.
 */
public class HistogramBucketsMeterFilter implements MeterFilter {

    private static final double[] BOUNDARIES =
            {5, 10, 25, 50, 75, 100, 250, 500, 750, 1_000, 2_500, 5_000, 7_500, 10_000};

    /** Micrometer expects the boundaries of time-based meters in nanoseconds. */
    private static final double[] TIMER_BOUNDARIES =
            Arrays.stream(BOUNDARIES).map(ms -> ms * TimeUnit.MILLISECONDS.toNanos(1)).toArray();

    @Override
    public DistributionStatisticConfig configure(Meter.Id id, DistributionStatisticConfig config) {
        if (config.isPublishingHistogram()) {
            return config;
        }
        double[] boundaries = id.getType() == Meter.Type.DISTRIBUTION_SUMMARY ? BOUNDARIES : TIMER_BOUNDARIES;
        return DistributionStatisticConfig.builder().serviceLevelObjectives(boundaries).build().merge(config);
    }
}
