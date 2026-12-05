package com.orderflow.exception;

public class DuplicateResourceException extends RuntimeException {
    public DuplicateResourceException(final String message) {
        super(message);
    }
}
