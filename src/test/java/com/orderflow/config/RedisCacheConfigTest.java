package com.orderflow.config;

import com.orderflow.dto.*;
import com.orderflow.entity.OrderStatus;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RedisCacheConfigTest {

    private final JsonMapper objectMapper = JsonMapper.builder().build();

    @Test
    void jackson3SerializersRoundTripAllCachedDtoRecordsAndLists() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 12, 30, 0);

        // 1. CategoryResponse
        CategoryResponse category = new CategoryResponse(1L, "Electronics", "Devices", now);
        var catSerializer = new JacksonJsonRedisSerializer<>(objectMapper, CategoryResponse.class);
        assertThat(catSerializer.deserialize(catSerializer.serialize(category))).isEqualTo(category);

        // 2. List<CategoryResponse>
        JavaType listType = objectMapper.getTypeFactory().constructCollectionType(List.class, CategoryResponse.class);
        var listSerializer = new JacksonJsonRedisSerializer<List<CategoryResponse>>(objectMapper, listType);
        List<CategoryResponse> categories = List.of(category);
        assertThat(listSerializer.deserialize(listSerializer.serialize(categories))).isEqualTo(categories);

        // 3. ProductResponse
        ProductResponse product = new ProductResponse(
                10L, "LAPTOP-16", "ProBook", "Workstation",
                new BigDecimal("1499.99"), 20, 1L, "Electronics", now, now);
        var prodSerializer = new JacksonJsonRedisSerializer<>(objectMapper, ProductResponse.class);
        assertThat(prodSerializer.deserialize(prodSerializer.serialize(product))).isEqualTo(product);

        // 4. CustomerResponse
        CustomerResponse customer = new CustomerResponse(5L, "Layla Hassan", "layla@example.com", "+1-555-0142", now);
        var custSerializer = new JacksonJsonRedisSerializer<>(objectMapper, CustomerResponse.class);
        assertThat(custSerializer.deserialize(custSerializer.serialize(customer))).isEqualTo(customer);

        // 5. OrderResponse
        OrderResponse order = new OrderResponse(
                99L, 5L, "Layla Hassan", "layla@example.com",
                OrderStatus.CONFIRMED, new BigDecimal("2999.98"),
                List.of(new OrderItemResponse(
                        1L, 10L, "LAPTOP-16", "ProBook", 2,
                        new BigDecimal("1499.99"), new BigDecimal("2999.98"))),
                now, now);
        var orderSerializer = new JacksonJsonRedisSerializer<>(objectMapper, OrderResponse.class);
        assertThat(orderSerializer.deserialize(orderSerializer.serialize(order))).isEqualTo(order);
    }
}
