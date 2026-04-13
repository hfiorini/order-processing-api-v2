package com.orders.exception;

public class DuplicateOrderException extends RuntimeException {
    public DuplicateOrderException(String orderId) {
        super("Order with orderId '" + orderId + "' already exists");
    }
}
