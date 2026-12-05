package com.orderflow.controller;

import com.orderflow.dto.ProductResponse;
import com.orderflow.exception.InsufficientStockException;
import com.orderflow.ratelimit.RateLimitPolicy;
import com.orderflow.ratelimit.RateLimitProperties;
import com.orderflow.ratelimit.RateLimitResult;
import com.orderflow.ratelimit.RateLimiterService;
import com.orderflow.service.ProductService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
@EnableConfigurationProperties(RateLimitProperties.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void allowRequestsByDefault() {
        when(rateLimiterService.tryConsume(anyString(), any(RateLimitPolicy.class)))
                .thenReturn(new RateLimitResult(true, 100, 99, 1_800_000_000L, 0L));
    }

    @Test
    void createValidatesNegativePriceAndMissingFields() throws Exception {
        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "",
                                  "name": "Laptop",
                                  "price": -10.00,
                                  "stockQuantity": -1,
                                  "categoryId": 1
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.sku").exists())
                .andExpect(jsonPath("$.fieldErrors.price").exists())
                .andExpect(jsonPath("$.fieldErrors.stockQuantity").exists());
    }

    @Test
    void adjustStockReturns409OnInsufficientStock() throws Exception {
        when(productService.adjustStock(eq(1L), any()))
                .thenThrow(new InsufficientStockException("LAPTOP-16", 10, 2));

        mockMvc.perform(patch("/api/v1/products/1/stock")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"quantityDelta": -10, "reason": "Write-off"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Insufficient stock for product 'LAPTOP-16': requested 10, available 2"));
    }

    @Test
    void listRejectsUnsupportedSortFieldWith400() throws Exception {
        mockMvc.perform(get("/api/v1/products?sort=hackerField,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Invalid sort field")));
    }

    @Test
    void getBySkuReturnsProduct() throws Exception {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 12, 0);
        when(productService.findBySku("LAPTOP-16")).thenReturn(new ProductResponse(
                1L, "LAPTOP-16", "ProBook 16", "Workstation",
                new BigDecimal("1499.99"), 10, 1L, "Electronics", now, now));

        mockMvc.perform(get("/api/v1/products/sku/LAPTOP-16"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("LAPTOP-16"))
                .andExpect(jsonPath("$.price").value(1499.99));
    }
}
