package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.config.CacheNames;
import com.orderflow.dto.CustomerRequest;
import com.orderflow.dto.CustomerResponse;
import com.orderflow.dto.PagedResponse;
import com.orderflow.entity.Customer;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.repository.CustomerRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CacheEvictionHelper cacheEvictionHelper;

    public CustomerService(
            final CustomerRepository customerRepository,
            final CacheEvictionHelper cacheEvictionHelper) {
        this.customerRepository = customerRepository;
        this.cacheEvictionHelper = cacheEvictionHelper;
    }

    public PagedResponse<CustomerResponse> search(final String search, final Pageable pageable) {
        Specification<Customer> spec = (root, query, cb) -> {
            if (search == null || search.isBlank()) {
                return cb.conjunction();
            }
            String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            Predicate nameMatch = cb.like(cb.lower(root.get("fullName")), pattern);
            Predicate emailMatch = cb.like(cb.lower(root.get("email")), pattern);
            return cb.or(nameMatch, emailMatch);
        };

        Page<CustomerResponse> page = customerRepository.findAll(spec, pageable).map(CustomerResponse::from);
        return PagedResponse.from(page);
    }

    @Cacheable(cacheNames = CacheNames.CUSTOMER_BY_ID, key = "#id")
    public CustomerResponse findById(final Long id) {
        return CustomerResponse.from(getCustomerOrThrow(id));
    }

    @Transactional
    public CustomerResponse create(final CustomerRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (customerRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateResourceException("Customer already exists with email: " + normalizedEmail);
        }

        Customer customer = new Customer(
                request.fullName().trim(),
                normalizedEmail,
                normalizeOptional(request.phone()));
        Customer saved = customerRepository.save(customer);
        return CustomerResponse.from(saved);
    }

    @Transactional
    public CustomerResponse update(final Long id, final CustomerRequest request) {
        Customer customer = getCustomerOrThrow(id);
        String normalizedEmail = normalizeEmail(request.email());

        if (customerRepository.existsByEmailIgnoreCaseAndIdNot(normalizedEmail, id)) {
            throw new DuplicateResourceException("Customer already exists with email: " + normalizedEmail);
        }

        customer.setFullName(request.fullName().trim());
        customer.setEmail(normalizedEmail);
        customer.setPhone(normalizeOptional(request.phone()));

        Customer saved = customerRepository.save(customer);
        cacheEvictionHelper.evictCustomer(id);
        return CustomerResponse.from(saved);
    }

    @Transactional
    public void delete(final Long id) {
        Customer customer = getCustomerOrThrow(id);
        customerRepository.delete(customer);
        cacheEvictionHelper.evictCustomer(id);
    }

    public Customer getCustomerOrThrow(final Long id) {
        return customerRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found with id: " + id));
    }

    private static String normalizeEmail(final String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String normalizeOptional(final String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
