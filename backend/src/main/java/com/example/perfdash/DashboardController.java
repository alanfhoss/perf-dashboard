package com.example.perfdash;

import com.example.perfdash.Models.Overview;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class DashboardController {

    private final MetricsService metrics;

    public DashboardController(MetricsService metrics) {
        this.metrics = metrics;
    }

    @GetMapping("/namespaces")
    public List<String> namespaces() {
        return metrics.namespaces();
    }

    @GetMapping("/overview")
    public Overview overview(@RequestParam String namespace,
                             @RequestParam(defaultValue = "15m") String range) {
        return metrics.overview(namespace, range);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
    }

    @ExceptionHandler(PrometheusException.class)
    public ResponseEntity<Map<String, String>> prometheusDown(PrometheusException e) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(Map.of("error", e.getMessage()));
    }
}
