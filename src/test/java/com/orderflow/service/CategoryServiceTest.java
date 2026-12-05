package com.orderflow.service;

import com.orderflow.dto.CategoryRequest;
import com.orderflow.dto.CategoryResponse;
import com.orderflow.entity.Category;
import com.orderflow.exception.DuplicateResourceException;
import com.orderflow.exception.ResourceNotFoundException;
import com.orderflow.repository.CategoryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @InjectMocks
    private CategoryService categoryService;

    @Test
    void findAllReturnsSortedCategories() {
        Category books = category(1L, "Books", "Printed media");
        Category electronics = category(2L, "Electronics", "Gadgets");
        when(categoryRepository.findAll(Sort.by("name").ascending())).thenReturn(List.of(books, electronics));

        List<CategoryResponse> result = categoryService.findAll();

        assertThat(result).hasSize(2);
        assertThat(result.get(0).name()).isEqualTo("Books");
        assertThat(result.get(1).name()).isEqualTo("Electronics");
    }

    @Test
    void createTrimsNameAndSavesCategory() {
        CategoryRequest request = new CategoryRequest("  Electronics  ", "  Laptops & phones  ");
        when(categoryRepository.existsByNameIgnoreCase("Electronics")).thenReturn(false);
        when(categoryRepository.save(any(Category.class))).thenAnswer(inv -> {
            Category saved = inv.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 10L);
            return saved;
        });

        CategoryResponse response = categoryService.create(request);

        assertThat(response.id()).isEqualTo(10L);
        assertThat(response.name()).isEqualTo("Electronics");
        assertThat(response.description()).isEqualTo("Laptops & phones");
    }

    @Test
    void createThrowsWhenDuplicateNameExists() {
        when(categoryRepository.existsByNameIgnoreCase("Electronics")).thenReturn(true);

        assertThatThrownBy(() -> categoryService.create(new CategoryRequest("Electronics", null)))
                .isInstanceOf(DuplicateResourceException.class)
                .hasMessageContaining("Electronics");

        verify(categoryRepository, never()).save(any());
    }

    @Test
    void updateChecksDuplicateExcludingSelf() {
        Category existing = category(5L, "Old Name", "Old desc");
        when(categoryRepository.findById(5L)).thenReturn(Optional.of(existing));
        when(categoryRepository.existsByNameIgnoreCaseAndIdNot("Electronics", 5L)).thenReturn(true);

        assertThatThrownBy(() -> categoryService.update(5L, new CategoryRequest("Electronics", "New")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void findByIdThrowsNotFoundWhenMissing() {
        when(categoryRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> categoryService.findById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    private static Category category(final Long id, final String name, final String description) {
        Category cat = new Category(name, description);
        ReflectionTestUtils.setField(cat, "id", id);
        return cat;
    }
}
