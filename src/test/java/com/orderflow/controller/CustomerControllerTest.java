package com.orderflow.controller;

import com.orderflow.dto.CustomerResponse;
import com.orderflow.dto.OrderSummaryResponse;
import com.orderflow.dto.PagedResponse;
import com.orderflow.entity.OrderStatus;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.ratelimit.RateLimitPolicy;
import com.orderflow.ratelimit.RateLimitProperties;
import com.orderflow.ratelimit.RateLimitResult;
import com.orderflow.ratelimit.RateLimiterService;
import com.orderflow.service.CustomerService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CustomerController.class)
@EnableConfigurationProperties(RateLimitProperties.class)
class CustomerControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CustomerService customerService;

    @MockitoBean
    private OrderService orderService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void allowRequestsByDefault() {
        when(rateLimiterService.tryConsume(anyString(), any(RateLimitPolicy.class)))
                .thenReturn(new RateLimitResult(true, 100, 99, 1_800_000_000L, 0L));
    }

    @Test
    void createValidatesInvalidEmailAndBlankName() throws Exception {
        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "", "email": "not-an-email"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.fullName").exists())
                .andExpect(jsonPath("$.fieldErrors.email").exists());
    }

    @Test
    void createReturns409WhenEmailAlreadyExists() throws Exception {
        when(customerService.create(any()))
                .thenThrow(new DuplicateResourceException("Customer already exists with email: layla@example.com"));

        mockMvc.perform(post("/api/v1/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName": "Layla Hassan", "email": "layla@example.com", "phone": "+1-555-0142"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void getCustomerOrdersReturnsPagedSummaries() throws Exception {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 10, 0);
        PagedResponse<OrderSummaryResponse> page = new PagedResponse<>(
                List.of(new OrderSummaryResponse(
                        10L, 1L, "Layla Hassan", OrderStatus.CONFIRMED, new BigDecimal("199.99"), now, now)),
                0, 20, 1, 1, true, true);
        when(orderService.findByCustomerId(eq(1L), any())).thenReturn(page);

        mockMvc.perform(get("/api/v1/customers/1/orders"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(10))
                .andExpect(jsonPath("$.content[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void getByIdReturnsCustomer() throws Exception {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 10, 0);
        when(customerService.findById(1L)).thenReturn(
                new CustomerResponse(1L, "Layla Hassan", "layla@example.com", "+1-555-0142", now));

        mockMvc.perform(get("/api/v1/customers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("layla@example.com"));
    }
}
