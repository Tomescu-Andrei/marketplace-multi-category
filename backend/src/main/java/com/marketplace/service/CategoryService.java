package com.marketplace.service;

import com.marketplace.dto.CategoryDetailsResponse;
import com.marketplace.dto.CategoryResponse;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.model.PcPartModels;
import com.marketplace.repository.CategoryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    static final List<String> CONDITIONS = List.of("Nouă", "Ca nouă", "Bună", "Uzată", "Defectă");
    private static final Map<String, List<String>> SUGGESTIONS = Map.of(
            "item_condition", CONDITIONS,
            "book_genre", List.of("Beletristică", "Manuale", "Cărți tehnice", "Benzi desenate", "Nonficțiune"),
            "os", List.of("Android", "iOS", "Windows", "Others"),
            "storage_type", List.of("SSD", "HDD", "eMMC", "Hybrid"),
            "energy_class", List.of("A", "B", "C", "D", "E", "F", "G"),
            "platform", List.of("PC", "PlayStation 5", "PlayStation 4", "Xbox Series X/S", "Nintendo Switch"),
            "panel_type", List.of("OLED", "QLED", "Mini LED", "LED", "IPS", "VA"),
            "frame_material", List.of("Aluminiu", "Carbon", "Oțel", "Titan"),
            "brakes", List.of("Disc hidraulic", "Disc mecanic", "V-Brake"));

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
        var attributes = repository.findAttributes(id);
        var suggestions = new HashMap<>(pcParts.suggestions(category.slug()));
        for (var field : attributes) {
            var choices = SUGGESTIONS.get(field.code());
            if (choices != null) suggestions.putIfAbsent(field.code(), choices);
        }
        return new CategoryDetailsResponse(category.id(), category.name(), category.slug(), category.parentId(),
                attributes, suggestions);
    }
}
