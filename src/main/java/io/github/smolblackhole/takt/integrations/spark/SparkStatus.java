package io.github.smolblackhole.takt.integrations.spark;

import java.util.Locale;
import java.util.StringJoiner;
import me.lucko.spark.api.SparkProvider;
import me.lucko.spark.api.statistic.StatisticWindow.MillisPerTick;
import me.lucko.spark.api.statistic.StatisticWindow.TicksPerSecond;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class SparkStatus {

    private static final Logger LOGGER = LoggerFactory.getLogger(SparkStatus.class);

    private SparkStatus() {}

    static String snapshot() {
        try {
            var spark = SparkProvider.get();
            var tps = spark.tps();
            var mspt = spark.mspt();
            var status =
                    new StringJoiner(" | ", "Spark: ", "")
                            .setEmptyValue("Spark tick measurements are not available");
            if (tps != null) {
                double recentTps = tps.poll(TicksPerSecond.SECONDS_10);
                status.add(String.format(Locale.ROOT, "%.2f TPS (10s)", recentTps));
            }
            if (mspt != null) {
                var minute = mspt.poll(MillisPerTick.MINUTES_1);
                String summary =
                        String.format(
                                Locale.ROOT,
                                "%.2f ms/tick mean, %.2f p95 (1m)",
                                minute.mean(),
                                minute.percentile95th());
                status.add(summary);
            }
            return status.toString();
        } catch (IllegalStateException unavailable) {
            return "Spark has not made its API available yet";
        } catch (LinkageError incompatible) {
            LOGGER.warn("Could not read the Spark API", incompatible);
            return "The installed Spark API is incompatible with Takt";
        }
    }
}
