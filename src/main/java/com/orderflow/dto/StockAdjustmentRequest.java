package com.orderflow.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record StockAdjustmentRequest(
        @NotNull(message = "Quantity delta is required")
        Integer quantityDelta,

        @Size(max = 200, message = "Reason must be at most 200 characters")
        String reason) {
}
