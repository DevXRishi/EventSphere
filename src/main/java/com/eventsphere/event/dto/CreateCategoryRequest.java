package com.eventsphere.event.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCategoryRequest(
        @NotBlank(message = "Category name is required")
        @Size(max = 80, message = "Category name must not exceed 80 characters")
        String categoryName,

        @Size(max = 500, message = "Description must not exceed 500 characters")
        String description
) {
}
