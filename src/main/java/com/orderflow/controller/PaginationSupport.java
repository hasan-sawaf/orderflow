package com.orderflow.controller;

import com.orderflow.exception.BusinessRuleException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.util.Set;

final class PaginationSupport {

    private static final int MAX_PAGE_SIZE = 100;

    private PaginationSupport() {
    }

    static Pageable createPageable(
            final int page,
            final int size,
            final String sort,
            final String defaultSortField,
            final Sort.Direction defaultDirection,
            final Set<String> allowedSortFields) {

        if (page < 0) {
            throw new BusinessRuleException("Page index must be zero or positive");
        }
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        if (sort == null || sort.isBlank()) {
            return PageRequest.of(page, safeSize, Sort.by(defaultDirection, defaultSortField));
        }

        String[] parts = sort.split(",", 2);
        String field = parts[0].trim();
        if (!allowedSortFields.contains(field)) {
            throw new BusinessRuleException(
                    "Invalid sort field '" + field + "'. Allowed fields: " + allowedSortFields);
        }

        Sort.Direction direction = defaultDirection;
        if (parts.length == 2 && !parts[1].isBlank()) {
            String dirToken = parts[1].trim();
            if ("asc".equalsIgnoreCase(dirToken)) {
                direction = Sort.Direction.ASC;
            } else if ("desc".equalsIgnoreCase(dirToken)) {
                direction = Sort.Direction.DESC;
            } else {
                throw new BusinessRuleException("Invalid sort direction '" + dirToken + "'. Use 'asc' or 'desc'");
            }
        }

        return PageRequest.of(page, safeSize, Sort.by(direction, field));
    }
}
