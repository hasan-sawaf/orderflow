package com.orderflow.controller;

import com.orderflow.dto.CategoryResponse;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.ratelimit.RateLimitPolicy;
import com.orderflow.ratelimit.RateLimitProperties;
import com.orderflow.ratelimit.RateLimitResult;
import com.orderflow.ratelimit.RateLimiterService;
import com.orderflow.service.CategoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CategoryController.class)
@EnableConfigurationProperties(RateLimitProperties.class)
class CategoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CategoryService categoryService;

    @MockitoBean
    private RateLimiterService rateLimiterService;

    @BeforeEach
    void allowRequestsByDefault() {
        when(rateLimiterService.tryConsume(anyString(), any(RateLimitPolicy.class)))
                .thenReturn(new RateLimitResult(true, 100, 99, 1_800_000_000L, 0L));
    }

    @Test
    void getAllReturnsCategoriesWithCorrelationAndRateLimitHeaders() throws Exception {
        when(categoryService.findAll()).thenReturn(List.of(
                new CategoryResponse(1L, "Electronics", "Devices", LocalDateTime.of(2026, 12, 1, 10, 0))));

        mockMvc.perform(get("/api/v1/categories"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(header().string("X-RateLimit-Limit", "100"))
                .andExpect(header().string("X-RateLimit-Remaining", "99"))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("Electronics"));
    }

    @Test
    void createReturnsValidationFieldErrorsWhenNameBlank() throws Exception {
        mockMvc.perform(post("/api/v1/categories")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "   ", "description": "Valid"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.name").value("Category name is required"));
    }

    @Test
    void getByIdReturns404ApiErrorWhenNotFound() throws Exception {
        when(categoryService.findById(999L))
                .thenThrow(new ResourceNotFoundException("Category not found with id: 999"));

        mockMvc.perform(get("/api/v1/categories/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message").value("Category not found with id: 999"));
    }
}
