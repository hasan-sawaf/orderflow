package com.orderflow.controller;

import com.orderflow.dto.PagedResponse;
import com.orderflow.dto.ProductRequest;
import com.orderflow.dto.ProductResponse;
import com.orderflow.dto.StockAdjustmentRequest;
import com.orderflow.service.ProductService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/products")
@Tag(name = "Products & Inventory", description = "Product catalog and inventory stock management")
public class ProductController {

    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of(
            "id", "sku", "name", "price", "stockQuantity", "createdAt", "updatedAt");

    private final ProductService productService;

    public ProductController(final ProductService productService) {
        this.productService = productService;
    }

    @GetMapping
    @Operation(summary = "List and filter products with pagination")
    public PagedResponse<ProductResponse> list(
            @RequestParam(defaultValue = "0") final int page,
            @RequestParam(defaultValue = "20") final int size,
            @RequestParam(defaultValue = "name,asc") final String sort,
            @RequestParam(required = false) final Long categoryId,
            @RequestParam(required = false) final String search,
            @RequestParam(required = false) final Boolean inStockOnly,
            @RequestParam(required = false) final BigDecimal minPrice,
            @RequestParam(required = false) final BigDecimal maxPrice) {

        Pageable pageable = PaginationSupport.createPageable(
                page, size, sort, "name", Sort.Direction.ASC, ALLOWED_SORT_FIELDS);
        return productService.search(categoryId, search, inStockOnly, minPrice, maxPrice, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a product by ID")
    public ProductResponse getById(@PathVariable final Long id) {
        return productService.findById(id);
    }

    @GetMapping("/sku/{sku}")
    @Operation(summary = "Get a product by SKU")
    public ProductResponse getBySku(@PathVariable final String sku) {
        return productService.findBySku(sku);
    }

    @GetMapping("/low-stock")
    @Operation(summary = "List products at or below the low-stock threshold")
    public List<ProductResponse> getLowStock(@RequestParam(defaultValue = "5") final int threshold) {
        return productService.findLowStock(threshold);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a new product")
    public ProductResponse create(@Valid @RequestBody final ProductRequest request) {
        return productService.create(request);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an existing product")
    public ProductResponse update(@PathVariable final Long id, @Valid @RequestBody final ProductRequest request) {
        return productService.update(id, request);
    }

    @PatchMapping("/{id}/stock")
    @Operation(summary = "Atomically adjust product inventory stock (positive for restock, negative for write-off)")
    public ProductResponse adjustStock(
            @PathVariable final Long id,
            @Valid @RequestBody final StockAdjustmentRequest request) {
        return productService.adjustStock(id, request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a product by ID")
    public void delete(@PathVariable final Long id) {
        productService.delete(id);
    }
}
