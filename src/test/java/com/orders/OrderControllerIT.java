package com.orders;

import com.orders.model.OrderItem;
import com.orders.model.OrderRequest;
import com.orders.model.OrderResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration tests for the reactive API.
 * Uses H2 R2DBC in-memory database.
 * Run with: mvn verify
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = {
        "spring.r2dbc.url=r2dbc:h2:mem:///testdb_it;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.r2dbc.username=sa",
        "spring.r2dbc.password=",
        "springdoc.api-docs.enabled=false",
        "springdoc.swagger-ui.enabled=false",
        "app.processing.min-delay-ms=10",
        "app.processing.max-delay-ms=20",
        "resilience4j.ratelimiter.instances.orderProcessing.limit-for-period=1000",
        "resilience4j.ratelimiter.instances.orderProcessing.limit-refresh-period=1s",
        "resilience4j.ratelimiter.instances.orderProcessing.timeout-duration=5s"
})
class OrderControllerIT {

    @Autowired
    private WebTestClient webTestClient;

    private OrderRequest createValidOrder(String orderId) {
        OrderItem item1 = new OrderItem("P001", "Laptop", 1, 999.99);
        OrderItem item2 = new OrderItem("P002", "Mouse", 2, 25.00);
        return new OrderRequest(orderId, "C001", 1049.99, List.of(item1, item2));
    }

    private void postOrderAndExpect201(OrderRequest request) {
        webTestClient.post().uri("/processOrder")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .exchange()
                .expectStatus().isCreated()
                .expectBody(OrderResponse.class)
                .value(r -> assertEquals("COMPLETED", r.getStatus()));
    }

    @Test
    @DisplayName("POST /processOrder - Valid order returns 201")
    void testProcessValidOrder() {
        webTestClient.post().uri("/processOrder")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(createValidOrder("IT-001"))
                .exchange()
                .expectStatus().isCreated()
                .expectBody()
                .jsonPath("$.orderId").isEqualTo("IT-001")
                .jsonPath("$.status").isEqualTo("COMPLETED")
                .jsonPath("$.calculatedTotal").isEqualTo(1049.99)
                .jsonPath("$.processingTimeMs").isNumber()
                .jsonPath("$.processedByThread").isNotEmpty();
    }

    @Test
    @DisplayName("POST /processOrder - Missing orderId returns 400")
    void testProcessInvalidOrder() {
        String invalidJson = """
                {
                    "customerId": "C001",
                    "orderAmount": 100.00,
                    "orderItems": [
                        {"productId": "P001", "productName": "Item", "quantity": 1, "unitPrice": 100.00}
                    ]
                }
                """;

        webTestClient.post().uri("/processOrder")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(invalidJson)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    @DisplayName("POST /processOrder - Empty items returns 400")
    void testProcessOrderWithoutItems() {
        String noItemsJson = """
                {
                    "orderId": "IT-NO-ITEMS",
                    "customerId": "C001",
                    "orderAmount": 100.00,
                    "orderItems": []
                }
                """;

        webTestClient.post().uri("/processOrder")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(noItemsJson)
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    @DisplayName("GET /orders/{orderId} - Existing order")
    void testGetExistingOrder() {
        postOrderAndExpect201(createValidOrder("IT-GET-001"));

        webTestClient.get().uri("/orders/IT-GET-001")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.orderId").isEqualTo("IT-GET-001")
                .jsonPath("$.status").isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("GET /orders/{orderId} - Non-existent returns 404")
    void testGetNonExistentOrder() {
        webTestClient.get().uri("/orders/NON-EXISTENT-999")
                .exchange()
                .expectStatus().isNotFound();
    }

    @Test
    @DisplayName("GET /orders/customer/{customerId} - Orders by customer")
    void testGetOrdersByCustomer() {
        OrderItem item = new OrderItem("P001", "Item", 1, 100.00);

        for (int i = 0; i < 3; i++) {
            postOrderAndExpect201(new OrderRequest("IT-CUST-" + i, "CUST-XYZ", 100.00, List.of(item)));
        }

        webTestClient.get().uri("/orders/customer/CUST-XYZ")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.length()").isEqualTo(3);
    }

    @Test
    @DisplayName("GET /metrics/orders - Metrics endpoint")
    void testMetricsEndpoint() {
        webTestClient.get().uri("/metrics/orders")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.inMemory_totalProcessed").isNumber()
                .jsonPath("$.inMemory_totalFailed").isNumber()
                .jsonPath("$.db_totalOrders").isNumber()
                .jsonPath("$.resilience_totalRateLimited").isNumber()
                .jsonPath("$.resilience_totalCircuitBroken").isNumber()
                .jsonPath("$.stack").isEqualTo("WebFlux + R2DBC + Resilience4j");
    }

    @Test
    @DisplayName("Concurrent load: 200 simultaneous requests")
    void testConcurrentLoad() throws Exception {
        int numRequests = 200;
        ExecutorService testExecutor = Executors.newFixedThreadPool(50);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numRequests);
        ConcurrentLinkedQueue<Integer> statusCodes = new ConcurrentLinkedQueue<>();

        for (int i = 0; i < numRequests; i++) {
            final int idx = i;
            testExecutor.submit(() -> {
                try {
                    startLatch.await();
                    OrderRequest request = createValidOrder("LOAD-" + String.format("%04d", idx));

                    webTestClient.post().uri("/processOrder")
                            .contentType(MediaType.APPLICATION_JSON)
                            .bodyValue(request)
                            .exchange()
                            .expectBody()
                            .consumeWith(result ->
                                    statusCodes.add(result.getStatus().value()));
                } catch (Exception e) {
                    statusCodes.add(500);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(120, TimeUnit.SECONDS), "Timeout in load test");

        long successCount = statusCodes.stream().filter(code -> code == 201).count();
        System.out.printf("=== Load test results ===%n");
        System.out.printf("Total requests:   %d%n", numRequests);
        System.out.printf("Successful (201): %d%n", successCount);
        System.out.printf("Success rate:     %.1f%%%n", (successCount * 100.0 / numRequests));

        assertEquals(numRequests, successCount, "All requests must succeed");

        testExecutor.shutdown();
    }
}
