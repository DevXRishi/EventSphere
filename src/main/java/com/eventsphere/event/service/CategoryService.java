package com.eventsphere.event.service;

import com.eventsphere.common.exception.DuplicateResourceException;
import com.eventsphere.common.exception.ResourceNotFoundException;
import com.eventsphere.event.dto.CategoryResponse;
import com.eventsphere.event.dto.CreateCategoryRequest;
import com.eventsphere.event.entity.Category;
import com.eventsphere.event.repository.CategoryRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CategoryService {

    private final CategoryRepository categoryRepository;
    private final TransactionTemplate requiresNewTxTemplate;

    public CategoryService(CategoryRepository categoryRepository, PlatformTransactionManager transactionManager) {
        this.categoryRepository = categoryRepository;
        this.requiresNewTxTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTxTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public List<CategoryResponse> getActiveCategories() {
        return categoryRepository.findByActiveTrue()
                .stream()
                .map(CategoryResponse::fromEntity)
                .toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CategoryResponse createCategory(CreateCategoryRequest request) {
        String trimmedName = request.categoryName().trim();
        try {
            return requiresNewTxTemplate.execute(status -> {
                if (categoryRepository.existsByCategoryName(trimmedName)) {
                    throw new DuplicateResourceException("Category already exists with name: " + trimmedName);
                }

                String description = request.description() != null ? request.description().trim() : null;
                Category category = new Category(trimmedName, description);
                Category saved = categoryRepository.saveAndFlush(category);

                return CategoryResponse.fromEntity(saved);
            });
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Category already exists with name: " + trimmedName);
        }
    }

    public Category getCategoryEntity(Long categoryId) {
        return categoryRepository.findById(categoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Category not found with id: " + categoryId));
    }
}
