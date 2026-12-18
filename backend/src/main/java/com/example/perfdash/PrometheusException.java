package com.example.perfdash;

/** Raised when Prometheus is unreachable or returns an error response. */
public class PrometheusException extends RuntimeException {

    public PrometheusException(String message, Throwable cause) {
        super(message, cause);
    }

    public PrometheusException(String message) {
        super(message);
    }
}
