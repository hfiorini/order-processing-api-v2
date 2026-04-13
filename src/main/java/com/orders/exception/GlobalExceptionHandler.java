package com.orders.exception;

import com.orders.model.OrderResponse;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.ratelimiter.RequestNotPermitted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.support.WebExchangeBindException;

import java.util.stream.Collectors;

/**
 * Global exception handler for the reactive API.
 * Handles validation errors, duplicates, rate limiting, and circuit breaker events.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<OrderResponse> handleValidation(WebExchangeBindException ex) {
        String errors = ex.getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        log.warn("Validation failed: {}", errors);
        return ResponseEntity.badRequest()
                .body(new OrderResponse(null, "ERROR", "Validation failed: " + errors, null, 0, null));
    }

    @ExceptionHandler(DuplicateOrderException.class)
    public ResponseEntity<OrderResponse> handleDuplicate(DuplicateOrderException ex) {
        log.warn("Duplicate order: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new OrderResponse(null, "DUPLICATE", ex.getMessage(), null, 0, null));
    }

    @ExceptionHandler(OrderValidationException.class)
    public ResponseEntity<OrderResponse> handleOrderValidation(OrderValidationException ex) {
        log.warn("Business validation error: {}", ex.getMessage());
        return ResponseEntity.badRequest()
                .body(new OrderResponse(null, "VALIDATION_ERROR", ex.getMessage(), null, 0, null));
    }

    @ExceptionHandler(RequestNotPermitted.class)
    public ResponseEntity<OrderResponse> handleRateLimit(RequestNotPermitted ex) {
        log.warn("Rate limit exceeded: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(new OrderResponse(null, "RATE_LIMITED",
                        "Too many requests. Please try again later.", null, 0, null));
    }

    @ExceptionHandler(CallNotPermittedException.class)
    public ResponseEntity<OrderResponse> handleCircuitBreaker(CallNotPermittedException ex) {
        log.warn("Circuit breaker OPEN: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new OrderResponse(null, "SERVICE_UNAVAILABLE",
                        "Service temporarily unavailable. Circuit breaker is open.", null, 0, null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<OrderResponse> handleGeneric(Exception ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new OrderResponse(null, "ERROR", "Internal server error", null, 0, null));
    }
}
