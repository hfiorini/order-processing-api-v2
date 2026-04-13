package com.orders.model;

public class OrderResponse {

    private String orderId;
    private String status;
    private String message;
    private Double calculatedTotal;
    private long processingTimeMs;
    private String processedByThread;

    public OrderResponse() {}

    public OrderResponse(String orderId, String status, String message,
                         Double calculatedTotal, long processingTimeMs, String processedByThread) {
        this.orderId = orderId;
        this.status = status;
        this.message = message;
        this.calculatedTotal = calculatedTotal;
        this.processingTimeMs = processingTimeMs;
        this.processedByThread = processedByThread;
    }

    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }

    public Double getCalculatedTotal() { return calculatedTotal; }
    public void setCalculatedTotal(Double calculatedTotal) { this.calculatedTotal = calculatedTotal; }

    public long getProcessingTimeMs() { return processingTimeMs; }
    public void setProcessingTimeMs(long processingTimeMs) { this.processingTimeMs = processingTimeMs; }

    public String getProcessedByThread() { return processedByThread; }
    public void setProcessedByThread(String processedByThread) { this.processedByThread = processedByThread; }
}
