package com.orderflow.service;

import com.orderflow.config.CacheEvictionHelper;
import com.orderflow.dto.CustomerRequest;
import com.orderflow.dto.CustomerResponse;
import com.orderflow.entity.Customer;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private CacheEvictionHelper cacheEvictionHelper;

    @InjectMocks
    private CustomerService customerService;

    @Test
    void createNormalizesEmailAndSavesCustomer() {
        CustomerRequest request = new CustomerRequest("  Layla Hassan ", "  LAYLA@Example.COM ", " +1-555-0100 ");
        when(customerRepository.existsByEmailIgnoreCase("layla@example.com")).thenReturn(false);
        when(customerRepository.save(any(Customer.class))).thenAnswer(inv -> {
            Customer c = inv.getArgument(0);
            ReflectionTestUtils.setField(c, "id", 15L);
            return c;
        });

        CustomerResponse response = customerService.create(request);

        assertThat(response.id()).isEqualTo(15L);
        assertThat(response.fullName()).isEqualTo("Layla Hassan");
        assertThat(response.email()).isEqualTo("layla@example.com");
        assertThat(response.phone()).isEqualTo("+1-555-0100");
    }

    @Test
    void createThrowsWhenDuplicateEmailExists() {
        when(customerRepository.existsByEmailIgnoreCase("layla@example.com")).thenReturn(true);

        assertThatThrownBy(() -> customerService.create(
                new CustomerRequest("Layla", "LAYLA@example.com", null)))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void updateEvictsCustomerCache() {
        Customer existing = new Customer("Old Name", "old@example.com", null);
        ReflectionTestUtils.setField(existing, "id", 3L);

        when(customerRepository.findById(3L)).thenReturn(Optional.of(existing));
        when(customerRepository.existsByEmailIgnoreCaseAndIdNot("new@example.com", 3L)).thenReturn(false);
        when(customerRepository.save(existing)).thenReturn(existing);

        CustomerResponse updated = customerService.update(
                3L, new CustomerRequest("New Name", "NEW@example.com", "555-9999"));

        assertThat(updated.email()).isEqualTo("new@example.com");
        verify(cacheEvictionHelper).evictCustomer(3L);
    }
}
