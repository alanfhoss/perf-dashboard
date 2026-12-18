package com.example.perfdash;

import java.util.List;
import java.util.Map;

/** Response records for the Prometheus client and the dashboard API. NaN/Infinity values are null. */
public final class Models {

    private Models() {
    }

    /** One instant-query result. */
    public record Sample(Map<String, String> labels, Double value) {
    }

    /** One point of a range result: epoch seconds and value. */
    public record Point(long time, Double value) {
    }

    /** One range-query result. */
    public record Timeseries(Map<String, String> labels, List<Point> points) {
    }

    /** One row of the services table. Values are null when Prometheus had no data. */
    public record ServiceRow(String workload, Double rps, Double errorPct, Double p95Ms) {
    }

    /** One row of the nodes table. */
    public record NodeRow(String node, Double cpuPct, Double memPct) {
    }

    /** Everything the dashboard needs for one namespace and time range. */
    public record Overview(
            String namespace,
            String range,
            List<Timeseries> gatewayRps,
            List<ServiceRow> services,
            List<NodeRow> nodes,
            List<Timeseries> nodeCpu,
            List<Timeseries> nodeMem) {
    }
}
