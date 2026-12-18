package com.example.perfdash;

import com.example.perfdash.Models.NodeRow;
import com.example.perfdash.Models.Overview;
import com.example.perfdash.Models.Sample;
import com.example.perfdash.Models.ServiceRow;
import com.example.perfdash.Models.Timeseries;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Builds the dashboard data from PromQL. Namespace and workload names are validated before they are
 * placed into a query, so callers cannot inject PromQL.
 */
@Service
public class MetricsService {

    private static final Logger log = LoggerFactory.getLogger(MetricsService.class);
    private static final Pattern NAME = Pattern.compile("^[a-z0-9-]+$");
    private static final Pattern WINDOW = Pattern.compile("^[0-9]+[smh]$");

    /** Allowed time ranges, with the sampling step for each. */
    private static final Map<String, Range> RANGES = Map.of(
            "15m", new Range(Duration.ofMinutes(15), Duration.ofSeconds(15)),
            "1h", new Range(Duration.ofHours(1), Duration.ofMinutes(1)),
            "6h", new Range(Duration.ofHours(6), Duration.ofMinutes(5)));

    private record Range(Duration span, Duration step) {
    }

    private final PrometheusClient prometheus;
    private final String gatewayWorkload;
    private final String rateWindow;

    public MetricsService(PrometheusClient prometheus, PrometheusProperties props) {
        this.prometheus = prometheus;
        this.gatewayWorkload = requireName(props.gatewayWorkload(), "gateway workload");
        if (!WINDOW.matcher(props.rateWindow()).matches()) {
            throw new IllegalArgumentException("invalid rate window: " + props.rateWindow());
        }
        this.rateWindow = props.rateWindow();
    }

    /** Namespaces Prometheus has seen, from kube_namespace_labels. */
    public List<String> namespaces() {
        return prometheus.query("count by (namespace) (kube_namespace_labels)").stream()
                .map(s -> s.labels().get("namespace"))
                .filter(n -> n != null)
                .sorted()
                .toList();
    }

    public Overview overview(String namespace, String range) {
        String ns = requireName(namespace, "namespace");
        Range r = RANGES.get(range);
        if (r == null) {
            throw new IllegalArgumentException("unsupported range: " + range + " (use 15m, 1h or 6h)");
        }

        // Gateway: requests the Istio gateway sent to each backend, by status code, over time.
        List<Timeseries> gatewayRps = prometheus.queryRange(
                "sum by (response_code) (rate(istio_requests_total{reporter=\"source\",source_workload=\""
                        + gatewayWorkload + "\"}[" + rateWindow + "]))",
                r.span(), r.step());

        // Services: current values per workload, measured at the receiving side.
        String inNs = "reporter=\"destination\",destination_workload_namespace=\"" + ns + "\"";
        Map<String, Double> rps = byWorkload(prometheus.query(
                "sum by (destination_workload) (rate(istio_requests_total{" + inNs + "}[" + rateWindow + "]))"));
        Map<String, Double> errors = byWorkload(prometheus.query(
                "100 * sum by (destination_workload) (rate(istio_requests_total{" + inNs
                        + ",response_code=~\"5..\"}[" + rateWindow + "])) / sum by (destination_workload) (rate(istio_requests_total{"
                        + inNs + "}[" + rateWindow + "]))"));
        Map<String, Double> p95 = byWorkload(prometheus.query(
                "histogram_quantile(0.95, sum by (le, destination_workload) (rate(istio_request_duration_milliseconds_bucket{"
                        + inNs + "}[" + rateWindow + "])))"));
        Set<String> workloads = new TreeSet<>();
        workloads.addAll(rps.keySet());
        workloads.addAll(errors.keySet());
        workloads.addAll(p95.keySet());
        List<ServiceRow> services = new ArrayList<>();
        for (String w : workloads) {
            services.add(new ServiceRow(w, rps.get(w), errors.get(w), p95.get(w)));
        }

        // Nodes: node-exporter reports "IP:9100", so map each IP to its node name via kube_node_info.
        Map<String, String> ipToNode = new HashMap<>();
        for (Sample info : prometheus.query("kube_node_info")) {
            ipToNode.put(info.labels().get("internal_ip"), info.labels().get("node"));
        }
        List<Timeseries> nodeCpu = named(prometheus.queryRange(
                "100 * (1 - avg by (instance) (rate(node_cpu_seconds_total{mode=\"idle\"}[" + rateWindow + "])))",
                r.span(), r.step()), ipToNode);
        List<Timeseries> nodeMem = named(prometheus.queryRange(
                "100 * (1 - node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes)",
                r.span(), r.step()), ipToNode);

        Map<String, Double> cpuNow = byNode(nodeCpu);
        Map<String, Double> memNow = byNode(nodeMem);
        Set<String> nodeNames = new TreeSet<>();
        nodeNames.addAll(cpuNow.keySet());
        nodeNames.addAll(memNow.keySet());
        List<NodeRow> nodes = new ArrayList<>();
        for (String n : nodeNames) {
            nodes.add(new NodeRow(n, cpuNow.get(n), memNow.get(n)));
        }

        return new Overview(ns, range, gatewayRps, services, nodes, nodeCpu, nodeMem);
    }

    private static String requireName(String value, String what) {
        if (value == null || !NAME.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid " + what + ": " + value);
        }
        return value;
    }

    private static Map<String, Double> byWorkload(List<Sample> samples) {
        Map<String, Double> out = new HashMap<>();
        for (Sample s : samples) {
            String w = s.labels().get("destination_workload");
            if (w != null) {
                out.put(w, s.value());
            }
        }
        return out;
    }

    private static Map<String, Double> byNode(List<Timeseries> series) {
        Map<String, Double> out = new HashMap<>();
        for (Timeseries t : series) {
            if (!t.points().isEmpty()) {
                out.put(t.labels().get("node"), t.points().get(t.points().size() - 1).value());
            }
        }
        return out;
    }

    /** Adds a "node" label to each series, using the IP-to-name map; falls back to the raw instance. */
    private static List<Timeseries> named(List<Timeseries> series, Map<String, String> ipToNode) {
        List<Timeseries> out = new ArrayList<>();
        for (Timeseries t : series) {
            String instance = t.labels().getOrDefault("instance", "");
            String ip = instance.contains(":") ? instance.substring(0, instance.lastIndexOf(':')) : instance;
            Map<String, String> labels = new HashMap<>(t.labels());
            String node = ipToNode.get(ip);
            if (node == null) {
                log.warn("no kube_node_info entry for {}; showing raw instance label", ip);
                node = instance;
            }
            labels.put("node", node);
            out.add(new Timeseries(labels, t.points()));
        }
        return out;
    }
}
