package com.orderflow.controller;

import com.orderflow.dto.OrderItemResponse;
import com.orderflow.dto.OrderResponse;
import com.orderflow.entity.OrderStatus;
import com.orderflow.exception.InvalidOrderStateException;
import com.orderflow.ratelimit.RateLimitPolicy;
import com.orderflow.ratelimit.RateLimitProperties;
import com.orderflow.ratelimit.RateLimitResult;
import com.orderflow.ratelimit.RateLimiterService;
import com.orderflow.service.OrderService;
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
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(OrderController.class)
@EnableConfigurationProperties(RateLimitProperties.class)
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void allowRequestsByDefault() {
        when(rateLimiterService.tryConsume(anyString(), any(RateLimitPolicy.class)))
                .thenReturn(new RateLimitResult(true, 15, 14, 1_800_000_000L, 0L));
    }

    @Test
    void createOrderReturns201AndAppliesOrderCreatePolicy() throws Exception {
        LocalDateTime now = LocalDateTime.of(2026, 12, 1, 12, 0);
        OrderResponse response = new OrderResponse(
                10L, 1L, "Layla Hassan", "layla@example.com",
                OrderStatus.PENDING, new BigDecimal("299.98"),
                List.of(new OrderItemResponse(
                        1L, 2L, "KB-01", "Mechanical Keyboard", 2,
                        new BigDecimal("149.99"), new BigDecimal("299.98"))),
                now, now);
        when(orderService.create(any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId": 1,
                                  "items": [
                                    { "productId": 2, "quantity": 2 }
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-RateLimit-Limit", "15"))
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(299.98));
    }

    @Test
    void createOrderReturns429WithRetryAfterWhenRateLimitExceeded() throws Exception {
        when(rateLimiterService.tryConsume(anyString(), eq(RateLimitPolicy.ORDER_CREATE)))
                .thenReturn(new RateLimitResult(false, 15, 0, 1_800_000_004L, 4L));

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 1, "items": [{"productId": 2, "quantity": 1}]}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "4"))
                .andExpect(header().string("X-RateLimit-Remaining", "0"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"));
    }

    @Test
    void updateStatusReturns409OnIllegalStateTransition() throws Exception {
        when(orderService.updateStatus(eq(10L), any()))
                .thenThrow(new InvalidOrderStateException("Cannot transition order from DELIVERED to CANCELLED"));

        mockMvc.perform(patch("/api/v1/orders/10/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"status": "CANCELLED"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value("Cannot transition order from DELIVERED to CANCELLED"));
    }
}
