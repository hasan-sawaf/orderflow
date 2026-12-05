package com.orderflow.controller;

import com.orderflow.dto.CustomerRequest;
import com.orderflow.dto.CustomerResponse;
import com.orderflow.dto.OrderSummaryResponse;
import com.orderflow.dto.PagedResponse;
import com.orderflow.service.CustomerService;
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
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers", description = "Customer profile and order history management")
public class CustomerController {

    private static final Set<String> CUSTOMER_SORT_FIELDS = Set.of("id", "fullName", "email", "createdAt");
    private static final Set<String> ORDER_SORT_FIELDS = Set.of("id", "status", "totalAmount", "createdAt", "updatedAt");

    private final CustomerService customerService;
    private final OrderService orderService;

    public CustomerController(final CustomerService customerService, final OrderService orderService) {
        this.customerService = customerService;
        this.orderService = orderService;
    }

    @GetMapping
    @Operation(summary = "List and search customers with pagination")
    public PagedResponse<CustomerResponse> list(
            @RequestParam(defaultValue = "0") final int page,
            @RequestParam(defaultValue = "20") final int size,
            @RequestParam(defaultValue = "createdAt,desc") final String sort,
            @RequestParam(required = false) final String search) {

        Pageable pageable = PaginationSupport.createPageable(
                page, size, sort, "createdAt", Sort.Direction.DESC, CUSTOMER_SORT_FIELDS);
        return customerService.search(search, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a customer by ID")
    public CustomerResponse getById(@PathVariable final Long id) {
        return customerService.findById(id);
    }

    @GetMapping("/{id}/orders")
    @Operation(summary = "List orders placed by a specific customer")
    public PagedResponse<OrderSummaryResponse> getCustomerOrders(
            @PathVariable final Long id,
            @RequestParam(defaultValue = "0") final int page,
            @RequestParam(defaultValue = "20") final int size,
            @RequestParam(defaultValue = "createdAt,desc") final String sort) {

        Pageable pageable = PaginationSupport.createPageable(
                page, size, sort, "createdAt", Sort.Direction.DESC, ORDER_SORT_FIELDS);
        return orderService.findByCustomerId(id, pageable);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a new customer")
    public CustomerResponse create(@Valid @RequestBody final CustomerRequest request) {
        return customerService.create(request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update customer details")
    public CustomerResponse update(@PathVariable final Long id, @Valid @RequestBody final CustomerRequest request) {
        return customerService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a customer by ID")
    public void delete(@PathVariable final Long id) {
        customerService.delete(id);
    }
}
