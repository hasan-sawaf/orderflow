package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.config.CacheNames;
import com.orderflow.dto.*;
import com.orderflow.entity.*;
import com.orderflow.exception.BusinessRuleException;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.InvalidOrderStateException;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.repository.OrderRepository;
import com.orderflow.repository.ProductRepository;
import jakarta.persistence.criteria.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@Transactional(readOnly = true)
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orderRepository;
    private final ProductRepository productRepository;
    private final CustomerService customerService;
    private final CacheEvictionHelper cacheEvictionHelper;

    public OrderService(
            final OrderRepository orderRepository,
            final ProductRepository productRepository,
            final CustomerService customerService,
            final CacheEvictionHelper cacheEvictionHelper) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
        this.customerService = customerService;
        this.cacheEvictionHelper = cacheEvictionHelper;
    }

    public PagedResponse<OrderSummaryResponse> findAll(
            final OrderStatus status,
            final Long customerId,
            final Pageable pageable) {

        Specification<Order> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (customerId != null) {
                predicates.add(cb.equal(root.get("customer").get("id"), customerId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<OrderSummaryResponse> page = orderRepository.findAll(spec, pageable).map(OrderSummaryResponse::from);
        return PagedResponse.from(page);
    }

    public PagedResponse<OrderSummaryResponse> findByCustomerId(final Long customerId, final Pageable pageable) {
        customerService.getCustomerOrThrow(customerId);
        Page<OrderSummaryResponse> page = orderRepository.findByCustomerId(customerId, pageable)
                .map(OrderSummaryResponse::from);
        return PagedResponse.from(page);
    }

    @Cacheable(cacheNames = CacheNames.ORDER_BY_ID, key = "#id")
    public OrderResponse findById(final Long id) {
        return OrderResponse.from(getDetailedOrderOrThrow(id));
    }

    @Transactional
    public OrderResponse create(final CreateOrderRequest request) {
        Customer customer = customerService.getCustomerOrThrow(request.customerId());

        // Reject duplicate product IDs in the same order request to match UQ_order_items_order_product
        Map<Long, Integer> quantitiesByProductId = new TreeMap<>();
        for (OrderItemRequest itemReq : request.items()) {
            if (quantitiesByProductId.put(itemReq.productId(), itemReq.quantity()) != null) {
                throw new BusinessRuleException("Duplicate productId in order items: " + itemReq.productId());
            }
        }

        // TreeMap iterates productIds in ascending order -> deadlock-free pessimistic row locking
        Order order = new Order(customer);
        List<Product> touchedProducts = new ArrayList<>(quantitiesByProductId.size());

        for (Map.Entry<Long, Integer> entry : quantitiesByProductId.entrySet()) {
            Long productId = entry.getKey();
            int quantity = entry.getValue();

            Product product = productRepository.findByIdForUpdate(productId)
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + productId));
            product.deductStock(quantity);
            order.addItem(product, quantity);
            touchedProducts.add(product);
        }

        Order saved = orderRepository.save(order);
        cacheEvictionHelper.evictProducts(touchedProducts);

        log.info("Order created [id={}, customerId={}, items={}, total={}]",
                saved.getId(), customer.getId(), saved.getItems().size(), saved.getTotalAmount());
        return OrderResponse.from(saved);
    }

    @Transactional
    public OrderResponse updateStatus(final Long orderId, final UpdateOrderStatusRequest request) {
        Order order = getDetailedOrderOrThrow(orderId);
        OrderStatus targetStatus = request.status();

        if (targetStatus == OrderStatus.CANCELLED) {
            return cancelOrderInternal(order);
        }

        order.transitionTo(targetStatus);
        Order saved = orderRepository.save(order);
        cacheEvictionHelper.evictOrder(orderId);

        log.info("Order status updated [id={}, status={}]", saved.getId(), saved.getStatus());
        return OrderResponse.from(saved);
    }

    @Transactional
    public OrderResponse cancel(final Long orderId) {
        Order order = getDetailedOrderOrThrow(orderId);
        return cancelOrderInternal(order);
    }

    @Transactional
    public OrderResponse addItem(final Long orderId, final OrderItemRequest request) {
        Order order = getDetailedOrderOrThrow(orderId);
        if (!order.getStatus().isEditable()) {
            throw new InvalidOrderStateException(
                    "Items can only be added to PENDING orders (current status: " + order.getStatus() + ")");
        }

        boolean alreadyExists = order.getItems().stream()
                .anyMatch(item -> item.getProduct().getId().equals(request.productId()));
        if (alreadyExists) {
            throw new DuplicateResourceException(
                    "Product " + request.productId() + " already exists in order " + orderId);
        }

        Product product = productRepository.findByIdForUpdate(request.productId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + request.productId()));
        product.deductStock(request.quantity());
        order.addItem(product, request.quantity());

        Order saved = orderRepository.saveAndFlush(order);
        cacheEvictionHelper.evictOrder(orderId);
        cacheEvictionHelper.evictProduct(product.getId(), product.getSku());
        return OrderResponse.from(saved);
    }

    @Transactional
    public OrderResponse removeItem(final Long orderId, final Long itemId) {
        Order order = getDetailedOrderOrThrow(orderId);
        if (!order.getStatus().isEditable()) {
            throw new InvalidOrderStateException(
                    "Items can only be removed from PENDING orders (current status: " + order.getStatus() + ")");
        }

        OrderItem target = order.getItems().stream()
                .filter(item -> item.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Order item " + itemId + " not found in order " + orderId));

        if (order.getItems().size() <= 1) {
            throw new BusinessRuleException(
                    "Cannot remove the last item from an order; cancel the order instead");
        }

        Product product = productRepository.findByIdForUpdate(target.getProduct().getId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product not found with id: " + target.getProduct().getId()));
        product.restoreStock(target.getQuantity());
        order.removeItem(target);

        Order saved = orderRepository.saveAndFlush(order);
        cacheEvictionHelper.evictOrder(orderId);
        cacheEvictionHelper.evictProduct(product.getId(), product.getSku());
        return OrderResponse.from(saved);
    }

    private OrderResponse cancelOrderInternal(final Order order) {
        if (!order.getStatus().isCancellable()) {
            throw new InvalidOrderStateException(
                    "Cannot cancel order in status " + order.getStatus());
        }

        // Restore stock in ascending productId order -> deadlock-free pessimistic locking
        Map<Long, Integer> quantitiesToRestore = new TreeMap<>();
        for (OrderItem item : order.getItems()) {
            quantitiesToRestore.put(item.getProduct().getId(), item.getQuantity());
        }

        List<Product> restoredProducts = new ArrayList<>(quantitiesToRestore.size());
        for (Map.Entry<Long, Integer> entry : quantitiesToRestore.entrySet()) {
            Product product = productRepository.findByIdForUpdate(entry.getKey())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found with id: " + entry.getKey()));
            product.restoreStock(entry.getValue());
            restoredProducts.add(product);
        }

        order.transitionTo(OrderStatus.CANCELLED);
        Order saved = orderRepository.save(order);
        cacheEvictionHelper.evictOrder(saved.getId());
        cacheEvictionHelper.evictProducts(restoredProducts);

        log.info("Order cancelled and stock restored [id={}, productsRestored={}]",
                saved.getId(), restoredProducts.size());
        return OrderResponse.from(saved);
    }

    private Order getDetailedOrderOrThrow(final Long id) {
        return orderRepository.findDetailedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found with id: " + id));
    }
}
