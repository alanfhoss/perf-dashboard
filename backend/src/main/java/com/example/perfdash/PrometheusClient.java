package com.example.perfdash;

import com.example.perfdash.Models.Point;
import com.example.perfdash.Models.Sample;
import com.example.perfdash.Models.Timeseries;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

/** Thin client for the Prometheus HTTP API: instant and range queries, parsed into records. */
@Component
public class PrometheusClient {

    private final RestClient rest;

    public PrometheusClient(RestClient.Builder builder, PrometheusProperties props) {
        this.rest = builder.baseUrl(props.url()).build();
    }

    /** Instant query, e.g. {@code count by (namespace) (kube_namespace_labels)}. */
    public List<Sample> query(String promql) {
        // "{query}" is a URI variable, so PromQL braces are sent as data, not expanded as template variables.
        JsonNode body = call(uri -> uri.path("/api/v1/query")
                .queryParam("query", "{query}")
                .build(promql));
        List<Sample> out = new ArrayList<>();
        for (JsonNode result : body.path("data").path("result")) {
            JsonNode value = result.path("value");
            out.add(new Sample(labels(result), parseValue(value.get(1))));
        }
        return out;
    }

    /** Range query over the last {@code span}, sampled every {@code step}. */
    public List<Timeseries> queryRange(String promql, Duration span, Duration step) {
        Instant end = Instant.now();
        Instant start = end.minus(span);
        JsonNode body = call(uri -> uri.path("/api/v1/query_range")
                .queryParam("query", "{query}")
                .queryParam("start", start.getEpochSecond())
                .queryParam("end", end.getEpochSecond())
                .queryParam("step", step.toSeconds())
                .build(promql));
        List<Timeseries> out = new ArrayList<>();
        for (JsonNode result : body.path("data").path("result")) {
            List<Point> points = new ArrayList<>();
            for (JsonNode pair : result.path("values")) {
                points.add(new Point(pair.get(0).asLong(), parseValue(pair.get(1))));
            }
            out.add(new Timeseries(labels(result), points));
        }
        return out;
    }

    private JsonNode call(Function<UriBuilder, URI> uri) {
        JsonNode body;
        try {
            body = rest.get().uri(uri).retrieve().body(JsonNode.class);
        } catch (RestClientException e) {
            throw new PrometheusException("Prometheus request failed: " + e.getMessage(), e);
        }
        if (body == null || !"success".equals(body.path("status").asText())) {
            String error = body == null ? "empty response" : body.path("error").asText("unknown error");
            throw new PrometheusException("Prometheus returned an error: " + error);
        }
        return body;
    }

    private static Map<String, String> labels(JsonNode result) {
        Map<String, String> labels = new TreeMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = result.path("metric").fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            labels.put(field.getKey(), field.getValue().asText());
        }
        return labels;
    }

    /** Prometheus sends values as strings; NaN and Infinity have no JSON form, so they become null. */
    static Double parseValue(JsonNode raw) {
        double d = Double.parseDouble(raw.asText());
        return Double.isFinite(d) ? d : null;
    }
}
