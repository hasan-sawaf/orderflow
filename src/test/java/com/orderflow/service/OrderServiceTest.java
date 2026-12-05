package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.dto.CreateOrderRequest;
import com.orderflow.dto.OrderItemRequest;
import com.orderflow.dto.OrderResponse;
import com.orderflow.dto.UpdateOrderStatusRequest;
import com.orderflow.entity.*;
import com.orderflow.exception.BusinessRuleException;
import com.orderflow.exception.InsufficientStockException;
import com.orderflow.exception.InvalidOrderStateException;
import com.orderflow.repository.OrderRepository;
import com.orderflow.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private CustomerService customerService;

    @Mock
    private CacheEvictionHelper cacheEvictionHelper;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createLocksProductsInAscendingOrderDeductsStockAndComputesTotal() {
        Customer customer = customer(1L, "Hasan", "hasan@example.com");
        Category category = category(1L, "Hardware");
        Product product2 = product(2L, "SKU-2", "Monitor", new BigDecimal("300.00"), 10, category);
        Product product5 = product(5L, "SKU-5", "Mouse", new BigDecimal("50.00"), 8, category);

        // Request passes product 5 BEFORE product 2 to verify sorted deadlock-free locking
        CreateOrderRequest request = new CreateOrderRequest(
                1L,
                List.of(new OrderItemRequest(5L, 2), new OrderItemRequest(2L, 1)));

        when(customerService.getCustomerOrThrow(1L)).thenReturn(customer);
        when(productRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(product2));
        when(productRepository.findByIdForUpdate(5L)).thenReturn(Optional.of(product5));
        when(orderRepository.save(any(Order.class))).thenAnswer(inv -> {
            Order saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 100L);
            return saved;
        });

        OrderResponse response = orderService.create(request);

        InOrder inOrder = inOrder(productRepository);
        inOrder.verify(productRepository).findByIdForUpdate(2L);
        inOrder.verify(productRepository).findByIdForUpdate(5L);

        assertThat(response.id()).isEqualTo(100L);
        assertThat(response.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(response.totalAmount()).isEqualByComparingTo("400.00");
        assertThat(product2.getStockQuantity()).isEqualTo(9);
        assertThat(product5.getStockQuantity()).isEqualTo(6);
        verify(cacheEvictionHelper).evictProducts(any());
    }

    @Test
    void createRejectsDuplicateProductIdsInSameOrder() {
        Customer customer = customer(1L, "Hasan", "hasan@example.com");
        when(customerService.getCustomerOrThrow(1L)).thenReturn(customer);

        CreateOrderRequest request = new CreateOrderRequest(
                1L,
                List.of(new OrderItemRequest(2L, 1), new OrderItemRequest(2L, 3)));

        assertThatThrownBy(() -> orderService.create(request))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Duplicate productId");

        verify(productRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void createThrowsInsufficientStockWhenRequestedExceedsAvailable() {
        Customer customer = customer(1L, "Hasan", "hasan@example.com");
        Category category = category(1L, "Hardware");
        Product product = product(2L, "SKU-LOW", "GPU", new BigDecimal("800.00"), 1, category);

        when(customerService.getCustomerOrThrow(1L)).thenReturn(customer);
        when(productRepository.findByIdForUpdate(2L)).thenReturn(Optional.of(product));

        assertThatThrownBy(() -> orderService.create(
                new CreateOrderRequest(1L, List.of(new OrderItemRequest(2L, 5)))))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("SKU-LOW");
    }

    @Test
    void updateStatusEnforcesOrderStateMachine() {
        Order order = pendingOrder(50L);
        when(orderRepository.findDetailedById(50L)).thenReturn(Optional.of(order));
        when(orderRepository.save(order)).thenReturn(order);

        // Legal: PENDING -> CONFIRMED
        OrderResponse confirmed = orderService.updateStatus(50L, new UpdateOrderStatusRequest(OrderStatus.CONFIRMED));
        assertThat(confirmed.status()).isEqualTo(OrderStatus.CONFIRMED);

        // Illegal: CONFIRMED -> DELIVERED (skipping SHIPPED)
        assertThatThrownBy(() -> orderService.updateStatus(50L, new UpdateOrderStatusRequest(OrderStatus.DELIVERED)))
                .isInstanceOf(InvalidOrderStateException.class);
    }

    @Test
    void cancelRestoresStockAndEvictsCaches() {
        Customer customer = customer(1L, "Hasan", "hasan@example.com");
        Category category = category(1L, "Hardware");
        Product product = product(4L, "SKU-4", "SSD", new BigDecimal("120.00"), 7, category);
        Order order = new Order(customer);
        ReflectionTestUtils.setField(order, "id", 77L);
        order.addItem(product, 3);

        when(orderRepository.findDetailedById(77L)).thenReturn(Optional.of(order));
        when(productRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(product));
        when(orderRepository.save(order)).thenReturn(order);

        OrderResponse cancelled = orderService.cancel(77L);

        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(product.getStockQuantity()).isEqualTo(10);
        verify(cacheEvictionHelper).evictOrder(77L);
        verify(cacheEvictionHelper).evictProducts(any());
    }

    @Test
    void cancelRejectsShippedOrder() {
        Order order = pendingOrder(88L);
        order.transitionTo(OrderStatus.CONFIRMED);
        order.transitionTo(OrderStatus.SHIPPED);

        when(orderRepository.findDetailedById(88L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.cancel(88L))
                .isInstanceOf(InvalidOrderStateException.class)
                .hasMessageContaining("SHIPPED");
    }

    @Test
    void removeItemRejectsRemovingLastItemFromOrder() {
        Order order = pendingOrder(91L);
        OrderItem onlyItem = order.getItems().get(0);
        ReflectionTestUtils.setField(onlyItem, "id", 500L);

        when(orderRepository.findDetailedById(91L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.removeItem(91L, 500L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("last item");
    }

    private static Order pendingOrder(final Long orderId) {
        Customer customer = customer(1L, "Hasan", "hasan@example.com");
        Category category = category(1L, "Hardware");
        Product product = product(10L, "SKU-10", "Laptop", new BigDecimal("999.00"), 5, category);
        Order order = new Order(customer);
        ReflectionTestUtils.setField(order, "id", orderId);
        order.addItem(product, 1);
        return order;
    }

    private static Customer customer(final Long id, final String name, final String email) {
        Customer c = new Customer(name, email, null);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private static Category category(final Long id, final String name) {
        Category c = new Category(name, null);
        ReflectionTestUtils.setField(c, "id", id);
        return c;
    }

    private static Product product(
            final Long id, final String sku, final String name,
            final BigDecimal price, final int stock, final Category category) {
        Product p = new Product(sku, name, null, price, stock, category);
        ReflectionTestUtils.setField(p, "id", id);
        return p;
    }
}
