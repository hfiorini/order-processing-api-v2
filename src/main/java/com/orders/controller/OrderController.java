package com.orders.controller;

import com.orders.entity.OrderEntity;
import com.orders.model.OrderRequest;
import com.orders.model.OrderResponse;
import com.orders.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reactive REST controller for the order processing system.
 * All endpoints return Mono or Flux (non-blocking).
 */
@RestController
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }


    @Tag(name = "Processing")
    @Operation(
            summary = "Process an order (reactive)",
            description = """
                    Processes an order through the fully reactive pipeline:
                    WebFlux -> R2DBC -> PostgreSQL (non-blocking).
                    
                    Protected by:
                    - **Rate Limiter**: max requests/second (429 if exceeded)
                    - **Circuit Breaker**: opens on DB failures (503 if open, fallback response)
                    """
    )
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Order processed successfully"),
            @ApiResponse(responseCode = "400", description = "Validation failed"),
            @ApiResponse(responseCode = "409", description = "Duplicate order"),
            @ApiResponse(responseCode = "429", description = "Rate limit exceeded"),
            @ApiResponse(responseCode = "503", description = "Circuit breaker open")
    })
    @PostMapping("/processOrder")
    public Mono<ResponseEntity<OrderResponse>> processOrder(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Order to process",
                    required = true,
                    content = @Content(
                            schema = @Schema(implementation = OrderRequest.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "orderId": "ORD-001",
                                      "customerId": "CUST-123",
                                      "orderAmount": 1049.99,
                                      "orderItems": [
                                        {"productId": "P001", "productName": "Laptop", "quantity": 1, "unitPrice": 999.99},
                                        {"productId": "P002", "productName": "Mouse", "quantity": 2, "unitPrice": 25.00}
                                      ]
                                    }
                                    """)
                    )
            )
            @Valid @RequestBody OrderRequest request) {

        return orderService.processOrder(request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }


    @Tag(name = "Database Queries")
    @Operation(summary = "List all orders from database")
    @GetMapping("/orders")
    public Flux<OrderEntity> getAllOrders() {
        return orderService.getAllOrders();
    }

    @Tag(name = "Database Queries")
    @Operation(summary = "Get order by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Order found"),
            @ApiResponse(responseCode = "404", description = "Order not found")
    })
    @GetMapping("/orders/{orderId}")
    public Mono<ResponseEntity<OrderEntity>> getOrderById(
            @Parameter(description = "Order ID", example = "ORD-001")
            @PathVariable String orderId) {
        return orderService.getOrderById(orderId)
                .map(ResponseEntity::ok)
                .defaultIfEmpty(ResponseEntity.notFound().build());
    }

    @Tag(name = "Database Queries")
    @Operation(summary = "Get orders by customer ID")
    @GetMapping("/orders/customer/{customerId}")
    public Flux<OrderEntity> getOrdersByCustomer(
            @Parameter(description = "Customer ID", example = "CUST-123")
            @PathVariable String customerId) {
        return orderService.getOrdersByCustomerId(customerId);
    }


    @Tag(name = "Metrics")
    @Operation(
            summary = "System metrics",
            description = "Returns processing metrics including rate limiter and circuit breaker stats."
    )
    @GetMapping("/metrics/orders")
    public Mono<ResponseEntity<Map<String, Object>>> getMetrics() {
        return orderService.getDbOrdersCount()
                .zipWith(orderService.getDbAvgProcessingTime().defaultIfEmpty(0.0))
                .map(tuple -> {
                    Map<String, Object> metrics = new LinkedHashMap<>();

                    // In-memory metrics
                    metrics.put("inMemory_totalProcessed", orderService.getTotalProcessed());
                    metrics.put("inMemory_totalFailed", orderService.getTotalFailed());
                    metrics.put("inMemory_count", orderService.getInMemoryCount());

                    // Resilience4j metrics
                    metrics.put("resilience_totalRateLimited", orderService.getTotalRateLimited());
                    metrics.put("resilience_totalCircuitBroken", orderService.getTotalCircuitBroken());

                    // Database metrics
                    metrics.put("db_totalOrders", tuple.getT1());
                    metrics.put("db_avgProcessingTimeMs",
                            String.format("%.2f", tuple.getT2()));

                    // Stack info
                    metrics.put("stack", "WebFlux + R2DBC + Resilience4j");

                    return ResponseEntity.ok(metrics);
                });
    }
}
