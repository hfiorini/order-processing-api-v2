package com.orders.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orders.entity.OrderEntity;
import com.orders.exception.DuplicateOrderException;
import com.orders.exception.OrderValidationException;
import com.orders.model.OrderItem;
import com.orders.model.OrderRequest;
import com.orders.model.OrderResponse;
import com.orders.repository.OrderRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;

/**
 * Reactive order processing service.
 *
 * Mono/Flux + Netty event loop + R2DBC (fully non-blocking)
 *
 * Key features:
 * - ConcurrentHashMap for in-memory duplicate detection
 * - R2DBC for non-blocking database persistence (replaces JPA)
 * - @CircuitBreaker: opens when DB failure rate exceeds threshold, returns fallback
 * - @RateLimiter: limits requests per second to prevent overload
 * - Mono.delayElement() for non-blocking delay (replaces Thread.sleep)
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final ConcurrentHashMap<String, String> processingOrders = new ConcurrentHashMap<>();
    private final OrderRepository orderRepository;
    private final ObjectMapper objectMapper;

    private final LongAdder totalProcessed = new LongAdder();
    private final LongAdder totalFailed = new LongAdder();
    private final LongAdder totalRateLimited = new LongAdder();
    private final LongAdder totalCircuitBroken = new LongAdder();

    @Value("${app.processing.min-delay-ms:100}")
    private int minDelayMs;

    @Value("${app.processing.max-delay-ms:500}")
    private int maxDelayMs;

    public OrderService(OrderRepository orderRepository, ObjectMapper objectMapper) {
        this.orderRepository = orderRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Process an order reactively with rate limiting and circuit breaker.
     *
     * @RateLimiter: limits to N requests/second (configured in application.properties).
     *   If exceeded, throws RequestNotPermitted -> 429 Too Many Requests.
     *
     * @CircuitBreaker: monitors DB failures.
     *   - CLOSED (normal): requests pass through.
     *   - OPEN (failures exceeded threshold): requests short-circuit to fallback.
     *   - HALF_OPEN (after wait): lets some requests through to test recovery.
     */
    @RateLimiter(name = "orderProcessing")
    @CircuitBreaker(name = "orderProcessing", fallbackMethod = "processOrderFallback")
    public Mono<OrderResponse> processOrder(OrderRequest request) {
        long startTime = System.currentTimeMillis();
        String threadName = Thread.currentThread().getName();

        log.info("[{}] Processing order: {}", threadName, request.getOrderId());

        // 1. Atomic duplicate detection in ConcurrentHashMap
        String existing = processingOrders.putIfAbsent(request.getOrderId(), "PROCESSING");
        if (existing != null) {
            totalFailed.increment();
            return Mono.error(new DuplicateOrderException(request.getOrderId()));
        }

        // 2. Validate business rules
        try {
            validateOrder(request);
        } catch (OrderValidationException e) {
            processingOrders.remove(request.getOrderId());
            totalFailed.increment();
            return Mono.error(e);
        }

        // 3. Calculate total
        double calculatedTotal = calculateTotal(request);

        // 4. Non-blocking delay
        int delay = ThreadLocalRandom.current().nextInt(minDelayMs, maxDelayMs + 1);

        return Mono.delay(Duration.ofMillis(delay))
                .flatMap(tick -> {
                    long processingTime = System.currentTimeMillis() - startTime;

                    // 5. Build entity and persist to DB (non-blocking via R2DBC)
                    OrderEntity entity = buildEntity(request, calculatedTotal, processingTime, threadName);

                    return orderRepository.save(entity)
                            .map(saved -> {
                                // 6. Mark as completed in memory
                                processingOrders.put(request.getOrderId(), "COMPLETED");
                                totalProcessed.increment();

                                log.info("[{}] Order {} processed in {}ms",
                                        threadName, request.getOrderId(), processingTime);

                                return new OrderResponse(
                                        request.getOrderId(),
                                        "COMPLETED",
                                        "Order processed successfully",
                                        calculatedTotal,
                                        processingTime,
                                        threadName
                                );
                            });
                })
                .onErrorResume(e -> {
                    if (!(e instanceof DuplicateOrderException) && !(e instanceof OrderValidationException)) {
                        processingOrders.remove(request.getOrderId());
                        totalFailed.increment();
                        log.error("[{}] Error processing order {}: {}",
                                threadName, request.getOrderId(), e.getMessage());
                    }
                    return Mono.error(e);
                });
    }

    /**
     * Fallback when circuit breaker is OPEN.
     * Returns a degraded response instead of failing completely.
     */
    public Mono<OrderResponse> processOrderFallback(OrderRequest request, Throwable t) {
        totalCircuitBroken.increment();
        log.warn("Circuit breaker fallback for order {}: {}", request.getOrderId(), t.getMessage());

        return Mono.just(new OrderResponse(
                request.getOrderId(),
                "SERVICE_DEGRADED",
                "Order queued for later processing. Service is recovering.",
                null, 0, null
        ));
    }

    private void validateOrder(OrderRequest request) {
        double calculatedFromItems = request.getOrderItems().stream()
                .mapToDouble(item -> item.getQuantity() * item.getUnitPrice())
                .sum();

        double tolerance = request.getOrderAmount() * 0.10;
        if (Math.abs(calculatedFromItems - request.getOrderAmount()) > tolerance) {
            throw new OrderValidationException(
                    String.format("Declared amount (%.2f) differs from calculated total (%.2f) by more than 10%%",
                            request.getOrderAmount(), calculatedFromItems));
        }
    }

    private double calculateTotal(OrderRequest request) {
        return request.getOrderItems().stream()
                .mapToDouble(OrderItem::getSubtotal)
                .sum();
    }

    private OrderEntity buildEntity(OrderRequest request, double calculatedTotal,
                                     long processingTime, String threadName) {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(request.getOrderId());
        entity.setCustomerId(request.getCustomerId());
        entity.setOrderAmount(request.getOrderAmount());
        entity.setCalculatedTotal(calculatedTotal);
        entity.setStatus("COMPLETED");
        entity.setProcessedAt(LocalDateTime.now());
        entity.setProcessingTimeMs(processingTime);
        entity.setProcessedByThread(threadName);

        try {
            entity.setOrderItemsJson(objectMapper.writeValueAsString(request.getOrderItems()));
        } catch (JsonProcessingException e) {
            entity.setOrderItemsJson("[]");
        }

        return entity;
    }


    public Flux<OrderEntity> getAllOrders() {
        return orderRepository.findAll();
    }

    public Mono<OrderEntity> getOrderById(String orderId) {
        return orderRepository.findById(orderId);
    }

    public Flux<OrderEntity> getOrdersByCustomerId(String customerId) {
        return orderRepository.findByCustomerId(customerId);
    }


    public long getTotalProcessed() { return totalProcessed.sum(); }
    public long getTotalFailed() { return totalFailed.sum(); }
    public long getTotalRateLimited() { return totalRateLimited.sum(); }
    public long getTotalCircuitBroken() { return totalCircuitBroken.sum(); }
    public int getInMemoryCount() { return processingOrders.size(); }

    public Mono<Long> getDbOrdersCount() {
        return orderRepository.count();
    }

    public Mono<Double> getDbAvgProcessingTime() {
        return orderRepository.findAverageProcessingTime();
    }
}
