package com.example.perfdash;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PerfDashboardApplication {

    public static void main(String[] args) {
        SpringApplication.run(PerfDashboardApplication.class, args);
    }
}
