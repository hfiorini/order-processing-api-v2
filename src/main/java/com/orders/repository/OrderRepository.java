package com.orders.repository;

import com.orders.entity.OrderEntity;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Reactive repository for customer_orders table.
 * All operations return Mono (single) or Flux (multiple) - fully non-blocking.
 */
@Repository
public interface OrderRepository extends ReactiveCrudRepository<OrderEntity, String> {

    Flux<OrderEntity> findByCustomerId(String customerId);

    Flux<OrderEntity> findByStatus(String status);

    Mono<Boolean> existsByOrderId(String orderId);

    Mono<Long> countByStatus(String status);

    @Query("SELECT AVG(processing_time_ms) FROM customer_orders WHERE status = 'COMPLETED'")
    Mono<Double> findAverageProcessingTime();
}
