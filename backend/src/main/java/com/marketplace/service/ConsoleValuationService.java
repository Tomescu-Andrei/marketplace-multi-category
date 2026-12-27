package com.marketplace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.Map;

@Service
public class ConsoleValuationService {
    public record Estimate(BigDecimal amount, String currency, int comparableCount, String basis) {}
    private record Neighbor(int distance, BigDecimal price) {}
    private final ListingRepository listings;
    private final CategoryService categories;

    public ConsoleValuationService(ListingRepository listings, CategoryService categories) {
        this.listings = listings;
        this.categories = categories;
    }

    // US loose console guide values observed 2026-12-07. Independent of local asking prices.
    private static final Map<String, String> GUIDE = Map.of(
            "PS5 Disc", "500.00", "PS5 Digital", "464.99", "PS5 Slim Disc", "656.25",
            "PS5 Slim Digital", "449.99", "Xbox Series X 1TB", "727.50",
            "Nintendo Switch Lite Gray", "107.49", "Nintendo Switch OLED White", "190.25");

    @Transactional(readOnly = true)
    public Estimate estimate(long id) {
        var target = listings.findById(id).orElseThrow(() -> new ResourceNotFoundException("Listing not found"));
        if (!"game-consoles".equals(categories.findById(target.categoryId()).slug()))
            throw new ResourceNotFoundException("Console listing not found");
        return calculate(target.categoryId(), id, target.currency(), target.attributes());
    }

    @Transactional(readOnly = true)
    public Estimate preview(ValuationPreviewRequest request) {
        var category = categories.findById(request.categoryId());
        if (!"game-consoles".equals(category.slug())) throw new ResourceNotFoundException("Console category not found");
        var attributes = ListingService.validateDetails(category, request.currency(), request.attributes());
        return calculate(category.id(), request.listingId(), request.currency(), attributes);
    }

    private Estimate calculate(long categoryId, Long excludeId, String currency, Map<String, JsonNode> a) {
        String model = a.get("console_model").asText().strip();
        var neighbors = listings.consoleComparables(categoryId, excludeId, currency, model).stream()
                .filter(row -> a.get("console_condition").equals(row.attributes().get("console_condition")))
                .map(row -> new Neighbor(
                        (a.get("original_packaging").equals(row.attributes().get("original_packaging")) ? 0 : 1)
                        + Math.min(4, Math.abs(a.get("controller_count").asInt() - row.attributes().get("controller_count").asInt())),
                        row.price()))
                .sorted(Comparator.comparingInt(Neighbor::distance)).limit(5).toList();
        if (neighbors.size() >= 3) {
            BigDecimal sum = BigDecimal.ZERO;
            int weights = 0;
            for (var n : neighbors) {
                // Distances are 0–5. Scaling all inverse weights by 60 keeps the calculation exact.
                int weight = 60 / (1 + n.distance());
                sum = sum.add(n.price().multiply(BigDecimal.valueOf(weight)));
                weights += weight;
            }
            return new Estimate(sum.divide(BigDecimal.valueOf(weights), 2, RoundingMode.HALF_UP),
                    currency, neighbors.size(), "LOCAL_ASKING_PRICES");
        }
        String guide = GUIDE.get(model);
        if (guide != null && !"Defectă".equals(a.get("console_condition").asText()))
            return new Estimate(new BigDecimal(guide), "USD", neighbors.size(), "US_LOOSE_GUIDE");
        return new Estimate(null, currency, neighbors.size(), "INSUFFICIENT_DATA");
    }
}
