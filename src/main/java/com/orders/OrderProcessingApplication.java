package com.orders;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Order Processing API - Reactive Stack.
 *
 * Stack: Spring WebFlux + R2DBC + Resilience4j (Circuit Breaker + Rate Limiter).
 * Fully non-blocking from HTTP to database.
 */
@SpringBootApplication
public class OrderProcessingApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderProcessingApplication.class, args);
    }
}
