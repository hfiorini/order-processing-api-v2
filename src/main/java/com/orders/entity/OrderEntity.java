package com.orders.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

import java.time.LocalDateTime;

/**
 * R2DBC entity mapped to the customer_orders table.
 * Uses @Version for optimistic locking.
 *
 * Note: R2DBC uses Spring Data annotations (@Table, @Id),
 * not JPA/Jakarta annotations (@Entity, @Column).
 */
@Table("customer_orders")
public class OrderEntity {

    @Id
    @Column("order_id")
    private String orderId;

    @Column("customer_id")
    private String customerId;

    @Column("order_amount")
    private Double orderAmount;

    @Column("calculated_total")
    private Double calculatedTotal;

    @Column("order_items_json")
    private String orderItemsJson;

    @Column("status")
    private String status;

    @Column("processed_at")
    private LocalDateTime processedAt;

    @Column("processing_time_ms")
    private Long processingTimeMs;

    @Column("processed_by_thread")
    private String processedByThread;

    @Version
    private Long version;

    public OrderEntity() {}

    // Getters and Setters
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }

    public String getCustomerId() { return customerId; }
    public void setCustomerId(String customerId) { this.customerId = customerId; }

    public Double getOrderAmount() { return orderAmount; }
    public void setOrderAmount(Double orderAmount) { this.orderAmount = orderAmount; }

    public Double getCalculatedTotal() { return calculatedTotal; }
    public void setCalculatedTotal(Double calculatedTotal) { this.calculatedTotal = calculatedTotal; }

    public String getOrderItemsJson() { return orderItemsJson; }
    public void setOrderItemsJson(String orderItemsJson) { this.orderItemsJson = orderItemsJson; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public LocalDateTime getProcessedAt() { return processedAt; }
    public void setProcessedAt(LocalDateTime processedAt) { this.processedAt = processedAt; }

    public Long getProcessingTimeMs() { return processingTimeMs; }
    public void setProcessingTimeMs(Long processingTimeMs) { this.processingTimeMs = processingTimeMs; }

    public String getProcessedByThread() { return processedByThread; }
    public void setProcessedByThread(String processedByThread) { this.processedByThread = processedByThread; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}
