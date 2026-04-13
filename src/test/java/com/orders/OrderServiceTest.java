package com.orders;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orders.entity.OrderEntity;
import com.orders.exception.DuplicateOrderException;
import com.orders.exception.OrderValidationException;
import com.orders.model.OrderItem;
import com.orders.model.OrderRequest;
import com.orders.model.OrderResponse;
import com.orders.repository.OrderRepository;
import com.orders.service.OrderService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Unit tests for the reactive OrderService.
 * Uses Mockito for OrderRepository and StepVerifier for reactive assertions.
 * Run with: mvn test
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(orderRepository, new ObjectMapper());
        ReflectionTestUtils.setField(orderService, "minDelayMs", 10);
        ReflectionTestUtils.setField(orderService, "maxDelayMs", 20);

        // Default mock: save returns what was passed in
        lenient().when(orderRepository.save(any(OrderEntity.class)))
                .thenAnswer(inv -> Mono.just(inv.getArgument(0)));
    }

    private OrderRequest createValidOrder(String orderId) {
        OrderItem item1 = new OrderItem("P001", "Laptop", 1, 999.99);
        OrderItem item2 = new OrderItem("P002", "Mouse", 2, 25.00);
        return new OrderRequest(orderId, "C001", 1049.99, List.of(item1, item2));
    }

    @Test
    @DisplayName("Process a valid order successfully")
    void testProcessValidOrder() {
        OrderRequest request = createValidOrder("ORD-001");

        StepVerifier.create(orderService.processOrder(request))
                .assertNext(response -> {
                    assertEquals("COMPLETED", response.getStatus());
                    assertEquals("ORD-001", response.getOrderId());
                    assertEquals(1049.99, response.getCalculatedTotal(), 0.01);
                    assertTrue(response.getProcessingTimeMs() > 0);
                    assertNotNull(response.getProcessedByThread());
                })
                .verifyComplete();

        verify(orderRepository, times(1)).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("Reject duplicate order via ConcurrentHashMap")
    void testRejectDuplicateOrder() {
        OrderRequest request1 = createValidOrder("ORD-DUP");

        // Process first order
        StepVerifier.create(orderService.processOrder(request1))
                .assertNext(r -> assertEquals("COMPLETED", r.getStatus()))
                .verifyComplete();

        // Second should fail with DuplicateOrderException
        OrderRequest request2 = createValidOrder("ORD-DUP");
        StepVerifier.create(orderService.processOrder(request2))
                .expectError(DuplicateOrderException.class)
                .verify();

        verify(orderRepository, times(1)).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("Reject order with inconsistent amount")
    void testRejectInconsistentAmount() {
        OrderItem item = new OrderItem("P001", "Laptop", 1, 100.00);
        OrderRequest request = new OrderRequest("ORD-BAD", "C001", 200.00, List.of(item));

        StepVerifier.create(orderService.processOrder(request))
                .expectError(OrderValidationException.class)
                .verify();

        verify(orderRepository, never()).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("Calculate total correctly with multiple items")
    void testTotalCalculation() {
        OrderItem item1 = new OrderItem("P001", "A", 3, 10.00);  // 30.00
        OrderItem item2 = new OrderItem("P002", "B", 2, 15.50);  // 31.00
        OrderRequest request = new OrderRequest("ORD-CALC", "C001", 61.00, List.of(item1, item2));

        StepVerifier.create(orderService.processOrder(request))
                .assertNext(r -> assertEquals(61.00, r.getCalculatedTotal(), 0.01))
                .verifyComplete();
    }

    @Test
    @DisplayName("Process 100 concurrent orders without data loss")
    void testConcurrentProcessing() throws Exception {
        int numOrders = 100;
        CountDownLatch latch = new CountDownLatch(numOrders);
        ConcurrentLinkedQueue<OrderResponse> responses = new ConcurrentLinkedQueue<>();
        ConcurrentLinkedQueue<Throwable> errors = new ConcurrentLinkedQueue<>();

        for (int i = 0; i < numOrders; i++) {
            String orderId = "CONC-" + String.format("%04d", i);
            OrderRequest request = createValidOrder(orderId);
            request.setOrderId(orderId);

            orderService.processOrder(request)
                    .subscribe(
                            r -> { responses.add(r); latch.countDown(); },
                            e -> { errors.add(e); latch.countDown(); }
                    );
        }

        assertTrue(latch.await(30, TimeUnit.SECONDS), "Timeout waiting for processing");
        assertEquals(0, errors.size(), "Should have no errors: " + errors);
        assertEquals(numOrders, responses.size(), "All orders must be processed");
        assertEquals(numOrders, orderService.getTotalProcessed());

        verify(orderRepository, times(numOrders)).save(any(OrderEntity.class));
    }

    @Test
    @DisplayName("Metrics update correctly")
    void testMetrics() {
        StepVerifier.create(orderService.processOrder(createValidOrder("MET-1")))
                .expectNextCount(1)
                .verifyComplete();

        StepVerifier.create(orderService.processOrder(createValidOrder("MET-2")))
                .expectNextCount(1)
                .verifyComplete();

        assertEquals(2, orderService.getTotalProcessed());
        assertEquals(0, orderService.getTotalFailed());
    }

    @Test
    @DisplayName("DB error increments failed counter and removes from map")
    void testDbErrorHandling() {
        when(orderRepository.save(any(OrderEntity.class)))
                .thenReturn(Mono.error(new RuntimeException("DB connection lost")));

        StepVerifier.create(orderService.processOrder(createValidOrder("ORD-FAIL")))
                .expectError(RuntimeException.class)
                .verify();

        assertEquals(1, orderService.getTotalFailed());
    }
}
