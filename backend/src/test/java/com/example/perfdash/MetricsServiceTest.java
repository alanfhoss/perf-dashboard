package com.example.perfdash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.perfdash.Models.Sample;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MetricsServiceTest {

    private final PrometheusClient prometheus = mock(PrometheusClient.class);
    private final MetricsService service = new MetricsService(prometheus,
            new PrometheusProperties("http://prom:9090", "edge-istio", "1m"));

    @Test
    void rejectsNamespaceThatCouldInjectPromql() {
        assertThatThrownBy(() -> service.overview("dev\"}[1m]) or vector(1)", "15m"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(prometheus, never()).query(anyString());
        verify(prometheus, never()).queryRange(anyString(), any(), any());
    }

    @Test
    void rejectsUppercaseAndEmptyNamespace() {
        assertThatThrownBy(() -> service.overview("Microservices", "15m"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.overview("", "15m"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnknownRange() {
        assertThatThrownBy(() -> service.overview("microservices-demo-dev", "7d"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unsupported range");
    }

    @Test
    void rejectsBadRateWindowAtConstruction() {
        assertThatThrownBy(() -> new MetricsService(prometheus,
                new PrometheusProperties("http://prom:9090", "edge-istio", "1m[5m]) or up")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void servicesQueryUsesValidatedNamespaceAndWindow() {
        when(prometheus.queryRange(anyString(), any(), any())).thenReturn(List.of());
        when(prometheus.query(anyString())).thenReturn(List.of());

        service.overview("microservices-demo-dev", "1h");

        // rps, error % and p95 queries all carry the namespace and the window.
        verify(prometheus, atLeastOnce()).query(contains("destination_workload_namespace=\"microservices-demo-dev\""));
        verify(prometheus, atLeastOnce()).query(contains("[1m]"));
        verify(prometheus).queryRange(contains("source_workload=\"edge-istio\""),
                eq(Duration.ofHours(1)), eq(Duration.ofMinutes(1)));
    }

    @Test
    void mapsNodeIpToNodeName() {
        when(prometheus.query("kube_node_info")).thenReturn(List.of(
                new Sample(Map.of("node", "fedora", "internal_ip", "192.168.1.140"), 1.0)));
        when(prometheus.queryRange(contains("node_cpu_seconds_total"), any(), any())).thenReturn(List.of(
                new Models.Timeseries(Map.of("instance", "192.168.1.140:9100"),
                        List.of(new Models.Point(1L, 21.0)))));
        when(prometheus.queryRange(contains("node_memory"), any(), any())).thenReturn(List.of());

        var overview = service.overview("microservices-demo-dev", "15m");

        assertThat(overview.nodes()).hasSize(1);
        assertThat(overview.nodes().get(0).node()).isEqualTo("fedora");
        assertThat(overview.nodes().get(0).cpuPct()).isEqualTo(21.0);
    }
}
