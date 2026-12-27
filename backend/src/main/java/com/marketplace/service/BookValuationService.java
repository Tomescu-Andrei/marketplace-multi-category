package com.marketplace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;

@Service
public class BookValuationService {
    static final List<String> CONDITIONS = List.of("Uzată", "Bună", "Foarte bună", "Ca nouă");
    private final ListingRepository listings;
    private final CategoryService categories;
    public BookValuationService(ListingRepository listings, CategoryService categories) {
        this.listings = listings;
        this.categories = categories;
    }

    public record Estimate(String status, BigDecimal amount, String currency, int comparableCount) {}
    private record Neighbor(int distance, BigDecimal price) {}

    @Transactional(readOnly = true)
    public Estimate estimate(long id) {
        var book = listings.findById(id).orElseThrow(() -> new ResourceNotFoundException("Listing not found"));
        if (!"books".equals(categories.findById(book.categoryId()).slug()))
            throw new ResourceNotFoundException("Book listing not found");
        return calculate(book.categoryId(), id, book.currency(), book.attributes());
    }

    @Transactional(readOnly = true)
    public Estimate preview(ValuationPreviewRequest request) {
        var category = categories.findById(request.categoryId());
        if (!"books".equals(category.slug())) throw new ResourceNotFoundException("Book category not found");
        // The ISBN identifies the edition even before the seller enters the required author.
        var attributes = ListingService.validateDetails(category, request.currency(), request.attributes(), Set.of("author"));
        return calculate(category.id(), request.listingId(), request.currency(), attributes);
    }

    private Estimate calculate(long categoryId, Long excludeId, String currency, Map<String, JsonNode> attributes) {
        var isbn = attributes.get("isbn");
        var condition = attributes.get("book_condition");
        if (isbn == null || isbn.isNull() || condition == null || !CONDITIONS.contains(condition.asText()))
            return new Estimate("MISSING_ATTRIBUTES", null, currency, 0);
        int grade = CONDITIONS.indexOf(condition.asText());
        var nearest = listings.bookComparables(categoryId, excludeId, currency, isbn.asText()).stream()
                .filter(row -> CONDITIONS.contains(row.condition()))
                .map(row -> new Neighbor(Math.abs(grade - CONDITIONS.indexOf(row.condition())), row.price()))
                .filter(n -> n.distance() <= 1)
                .sorted(Comparator.comparingInt(Neighbor::distance)).limit(5).toList();
        if (nearest.size() < 3) return new Estimate("INSUFFICIENT_DATA", null, currency, nearest.size());
        BigDecimal sum = BigDecimal.ZERO;
        int weights = 0;
        for (var n : nearest) {
            int weight = n.distance() == 0 ? 2 : 1;
            sum = sum.add(n.price().multiply(BigDecimal.valueOf(weight)));
            weights += weight;
        }
        return new Estimate("LOCAL_ASKING_PRICES", sum.divide(BigDecimal.valueOf(weights), 2, RoundingMode.HALF_UP),
                currency, nearest.size());
    }
}
