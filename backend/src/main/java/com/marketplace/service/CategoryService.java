package com.marketplace.service;

import com.marketplace.dto.CategoryDetailsResponse;
import com.marketplace.dto.CategoryResponse;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.model.PcPartModels;
import com.marketplace.repository.CategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    private final CategoryRepository repository;
    private final PcPartModels pcParts;

    public CategoryService(CategoryRepository repository, PcPartModels pcParts) {
        this.repository = repository;
        this.pcParts = pcParts;
    }

    public List<CategoryResponse> findAll() {
        return repository.findAll();
    }

    public CategoryDetailsResponse findById(long id) {
        var category = repository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Category " + id + " was not found"));
        return new CategoryDetailsResponse(category.id(), category.name(), category.slug(), category.parentId(),
                repository.findAttributes(id), pcParts.suggestions(category.slug()));
    }
}
