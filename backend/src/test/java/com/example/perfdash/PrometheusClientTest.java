package com.example.perfdash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.example.perfdash.Models.Sample;
import com.example.perfdash.Models.Timeseries;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class PrometheusClientTest {

    private static final String BASE = "http://prom:9090";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final PrometheusClient client = new PrometheusClient(builder,
            new PrometheusProperties(BASE, "edge-istio", "1m"));

    @Test
    void parsesInstantVector() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/api/v1/query")))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"vector","result":[
                          {"metric":{"namespace":"microservices-demo-dev"},"value":[1734500000,"1"]},
                          {"metric":{"namespace":"kube-system"},"value":[1734500000,"1"]}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        java.util.List<Sample> samples = client.query("count by (namespace) (kube_namespace_labels)");

        assertThat(samples).hasSize(2);
        assertThat(samples.get(0).labels()).containsEntry("namespace", "microservices-demo-dev");
        assertThat(samples.get(0).value()).isEqualTo(1.0);
        server.verify();
    }

    @Test
    void parsesRangeMatrixAndTurnsNaNIntoNull() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/api/v1/query_range")))
                .andRespond(withSuccess("""
                        {"status":"success","data":{"resultType":"matrix","result":[
                          {"metric":{"instance":"192.168.1.111:9100"},
                           "values":[[1734500000,"17.5"],[1734500015,"NaN"]]}
                        ]}}
                        """, MediaType.APPLICATION_JSON));

        java.util.List<Timeseries> series = client.queryRange("q", Duration.ofMinutes(15), Duration.ofSeconds(15));

        assertThat(series).hasSize(1);
        assertThat(series.get(0).labels()).containsEntry("instance", "192.168.1.111:9100");
        assertThat(series.get(0).points().get(0).value()).isEqualTo(17.5);
        assertThat(series.get(0).points().get(1).value()).isNull();
        assertThat(series.get(0).points().get(1).time()).isEqualTo(1734500015L);
    }

    @Test
    void prometheusErrorStatusBecomesException() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/api/v1/query")))
                .andRespond(withSuccess("""
                        {"status":"error","errorType":"bad_data","error":"parse error"}
                        """, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.query("bad("))
                .isInstanceOf(PrometheusException.class)
                .hasMessageContaining("parse error");
    }

    @Test
    void serverErrorBecomesException() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE + "/api/v1/query")))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.query("up"))
                .isInstanceOf(PrometheusException.class)
                .hasMessageContaining("Prometheus request failed");
    }
}
