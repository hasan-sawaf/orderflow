package com.orderflow.exception;

public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(final String message) {
        super(message);
    }

    public InsufficientStockException(final String productSku, final int requested, final int available) {
        super("Insufficient stock for product '" + productSku + "': requested " + requested + ", available " + available);
    }
}
