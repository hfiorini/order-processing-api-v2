package com.orders.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI orderProcessingOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Order Processing API - Reactive")
                        .description("""
                                Reactive order processing API built with:
                                - **Spring WebFlux**: non-blocking HTTP (Netty)
                                - **R2DBC**: non-blocking database access (PostgreSQL)
                                - **Resilience4j Circuit Breaker**: fault tolerance for DB failures
                                - **Resilience4j Rate Limiter**: request throttling
                                - **ConcurrentHashMap**: in-memory duplicate detection
                                """)
                        .version("2.0.0"))
                .servers(List.of(
                        new Server().url("http://localhost:8081").description("Local / Docker")))
                .tags(List.of(
                        new Tag().name("Processing").description("Order processing with rate limiting and circuit breaker"),
                        new Tag().name("Database Queries").description("Query orders from PostgreSQL via R2DBC"),
                        new Tag().name("Metrics").description("System and resilience metrics")
                ));
    }
}
