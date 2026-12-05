package com.orderflow.controller;

import com.orderflow.dto.*;
import com.orderflow.entity.OrderStatus;
import com.orderflow.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.Set;

@RestController
@RequestMapping("/api/v1/orders")
@Tag(name = "Orders", description = "Transactional order creation, lifecycle transitions, line items, and cancellation")
public class OrderController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("id", "status", "totalAmount", "createdAt", "updatedAt");

    private final OrderService orderService;

    public OrderController(final OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping
    @Operation(summary = "List and filter orders with pagination")
    public PagedResponse<OrderSummaryResponse> list(
            @RequestParam(defaultValue = "0") final int page,
            @RequestParam(defaultValue = "20") final int size,
            @RequestParam(defaultValue = "createdAt,desc") final String sort,
            @RequestParam(required = false) final OrderStatus status,
            @RequestParam(required = false) final Long customerId) {

        Pageable pageable = PaginationSupport.createPageable(
                page, size, sort, "createdAt", Sort.Direction.DESC, ALLOWED_SORT_FIELDS);
        return orderService.findAll(status, customerId, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get full order details including line items")
    public OrderResponse getById(@PathVariable final Long id) {
        return orderService.findById(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Place a new order and atomically reserve product stock")
    public OrderResponse create(@Valid @RequestBody final CreateOrderRequest request) {
        return orderService.create(request);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Transition order status according to the order lifecycle state machine")
    public OrderResponse updateStatus(
            @PathVariable final Long id,
            @Valid @RequestBody final UpdateOrderStatusRequest request) {
        return orderService.updateStatus(id, request);
    }

    @PostMapping("/{id}/items")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Add a line item to a PENDING order and deduct stock")
    public OrderResponse addItem(
            @PathVariable final Long id,
            @Valid @RequestBody final OrderItemRequest request) {
        return orderService.addItem(id, request);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    @Operation(summary = "Remove a line item from a PENDING order and restore stock")
    public OrderResponse removeItem(
            @PathVariable final Long id,
            @PathVariable final Long itemId) {
        return orderService.removeItem(id, itemId);
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "Cancel a PENDING or CONFIRMED order and restore reserved stock")
    public OrderResponse cancel(@PathVariable final Long id) {
        return orderService.cancel(id);
    }
}
