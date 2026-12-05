package com.orderflow.exception;

public class BusinessRuleException extends RuntimeException {

    public BusinessRuleException(final String message) {
        super(message);
    }
}
