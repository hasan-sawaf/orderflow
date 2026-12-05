package com.orderflow.dto;

import com.orderflow.entity.Customer;

import java.time.LocalDateTime;

public record CustomerResponse(
        Long id,
        String fullName,
        String email,
        String phone,
        LocalDateTime createdAt) {

    public static CustomerResponse from(final Customer customer) {
        return new CustomerResponse(
                customer.getId(),
                customer.getFullName(),
                customer.getEmail(),
                customer.getPhone(),
                customer.getCreatedAt());
    }
}
