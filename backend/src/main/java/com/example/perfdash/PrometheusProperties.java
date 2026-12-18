package com.example.perfdash;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for the Prometheus connection and the PromQL queries.
 *
 * @param url             Prometheus base URL (port-forwarded locally in dev).
 * @param gatewayWorkload Istio gateway workload label, e.g. "edge-istio".
 * @param rateWindow      Window for rate() expressions, e.g. "1m".
 */
@ConfigurationProperties(prefix = "prometheus")
public record PrometheusProperties(
        @DefaultValue("http://localhost:9090") String url,
        @DefaultValue("edge-istio") String gatewayWorkload,
        @DefaultValue("1m") String rateWindow) {
}
