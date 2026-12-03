package com.eventsphere.event.service;

import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.dto.CategoryResponse;
import com.eventsphere.event.dto.CreateCategoryRequest;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.repository.CategoryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CategoryServiceTest {

    @Mock
    private CategoryRepository categoryRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private CategoryService categoryService;

    @Test
    @DisplayName("Get active categories returns only active ones")
    void testGetActiveCategories() {
        Category c1 = new Category("Music", "Live music concerts");
        c1.setCategoryId(1L);
        Category c2 = new Category("Sports", "Competitive sports events");
        c2.setCategoryId(2L);

        when(categoryRepository.findByActiveTrue()).thenReturn(List.of(c1, c2));

        List<CategoryResponse> categories = categoryService.getActiveCategories();

        assertEquals(2, categories.size());
        assertEquals("Music", categories.get(0).categoryName());
        assertEquals("Sports", categories.get(1).categoryName());
        assertTrue(categories.get(0).active());
    }

    @Test
    @DisplayName("Create category succeeds when name is unique")
    void testCreateCategorySuccess() {
        CreateCategoryRequest request = new CreateCategoryRequest("Workshops", "Educational hands-on sessions");

        when(categoryRepository.existsByCategoryName("Workshops")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class))).thenAnswer(invocation -> {
            Category c = invocation.getArgument(0);
            c.setCategoryId(10L);
            return c;
        });

        CategoryResponse response = categoryService.createCategory(request);

        assertNotNull(response);
        assertEquals(10L, response.categoryId());
        assertEquals("Workshops", response.categoryName());
        assertEquals("Educational hands-on sessions", response.description());
        assertTrue(response.active());
    }

    @Test
    @DisplayName("Create category throws DuplicateResourceException when name already exists")
    void testCreateCategoryDuplicate() {
        CreateCategoryRequest request = new CreateCategoryRequest("Music", "Duplicate music category");

        when(categoryRepository.existsByCategoryName("Music")).thenReturn(true);

        assertThrows(DuplicateResourceException.class, () ->
                categoryService.createCategory(request)
        );
    }

    @Test
    @DisplayName("Create category translates concurrent unique constraint violation to DuplicateResourceException")
    void testCreateCategoryConcurrentConstraintViolation() {
        CreateCategoryRequest request = new CreateCategoryRequest("Workshops", "Concurrent insert");

        when(categoryRepository.existsByCategoryName("Workshops")).thenReturn(false);
        when(categoryRepository.saveAndFlush(any(Category.class)))
                .thenThrow(new DataIntegrityViolationException("categories_category_name_key"));

        assertThrows(DuplicateResourceException.class, () ->
                categoryService.createCategory(request)
        );
    }

    @Test
    @DisplayName("Get category entity throws ResourceNotFoundException when id does not exist")
    void testGetCategoryNotFound() {
        when(categoryRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () ->
                categoryService.getCategoryEntity(99L)
        );
    }
}
