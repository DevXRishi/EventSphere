package com.eventsphere.event.dto;

import com.eventsphere.event.entity.Category;

import java.time.Instant;

public record CategoryResponse(
        Long categoryId,
        String categoryName,
        String description,
        boolean active,
        Instant createdAt
) {
    public static CategoryResponse fromEntity(Category category) {
        return new CategoryResponse(
                category.getCategoryId(),
                category.getCategoryName(),
                category.getDescription(),
                category.isActive(),
                category.getCreatedAt()
        );
    }
}
