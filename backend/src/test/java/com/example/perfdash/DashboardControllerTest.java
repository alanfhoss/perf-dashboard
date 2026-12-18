package com.example.perfdash;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(DashboardController.class)
class DashboardControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private MetricsService metrics;

    @Test
    void listsNamespaces() throws Exception {
        when(metrics.namespaces()).thenReturn(List.of("kube-system", "microservices-demo-dev"));

        mvc.perform(get("/api/namespaces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[1]").value("microservices-demo-dev"));
    }

    @Test
    void invalidNamespaceIsBadRequest() throws Exception {
        when(metrics.overview(anyString(), anyString()))
                .thenThrow(new IllegalArgumentException("invalid namespace: Bad!"));

        mvc.perform(get("/api/overview").param("namespace", "Bad!"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid namespace: Bad!"));
    }

    @Test
    void prometheusFailureIsBadGateway() throws Exception {
        when(metrics.overview(anyString(), anyString()))
                .thenThrow(new PrometheusException("Prometheus request failed: connection refused"));

        mvc.perform(get("/api/overview").param("namespace", "microservices-demo-dev"))
                .andExpect(status().isBadGateway());
    }
}
