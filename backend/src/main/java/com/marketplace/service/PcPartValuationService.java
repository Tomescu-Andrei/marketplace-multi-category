package com.marketplace.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.marketplace.dto.CategoryDetailsResponse;
import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.dto.PcPartValuationResponse;
import com.marketplace.dto.PcPartValuationResponse.Comparison;
import com.marketplace.dto.PcPartValuationResponse.PriceFactor;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.model.PcPartModels;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class PcPartValuationService {
    // ECB reference rates per EUR, Official Journal C/2025/3656, the catalog snapshot date.
    private static final String RATE_DATE = "2025-07-23";
    private static final BigDecimal USD_PER_EUR = new BigDecimal("1.1726");
    private static final BigDecimal RON_PER_EUR = new BigDecimal("5.0690");
    private final ListingRepository listings;
    private final CategoryService categories;
    private final PcPartModels models;

    public PcPartValuationService(ListingRepository listings, CategoryService categories, PcPartModels models) {
        this.listings = listings;
        this.categories = categories;
        this.models = models;
    }

    @Transactional(readOnly = true)
    public PcPartValuationResponse estimate(long id) {
        var target = listings.findById(id).orElseThrow(() -> new ResourceNotFoundException("Listing not found"));
        var category = categories.findById(target.categoryId());
        if (!models.supports(category.slug())) throw new ResourceNotFoundException("PC part listing not found");

        return calculate(category, id, target.currency(), target.attributes());
    }

    @Transactional(readOnly = true)
    public PcPartValuationResponse preview(ValuationPreviewRequest request) {
        var category = categories.findById(request.categoryId());
        if (!models.supports(category.slug())) throw new ResourceNotFoundException("PC part category not found");
        var attributes = ListingService.validateDetails(category, request.currency(), request.attributes());
        return calculate(category, request.listingId(), request.currency(), attributes);
    }

    private PcPartValuationResponse calculate(CategoryDetailsResponse category, Long excludeId, String currency,
                                               Map<String, JsonNode> attributes) {
        long categoryId = category.id();
        var prediction = models.explain(category.slug(), attributes);
        var catalog = prediction.map(p -> BigDecimal.valueOf(p.usd()).setScale(2, RoundingMode.HALF_UP)).orElse(null);
        var explanations = prediction.map(p -> category.attributes().stream()
                .filter(field -> p.multipliers().containsKey(field.code()))
                .map(field -> new PriceFactor(field.code(), field.name(), attributes.get(field.code()).asText(),
                        p.multipliers().get(field.code())))
                .toList()).orElse(List.of());
        var factor = BigDecimal.valueOf(models.intervalFactor(category.slug()));
        var low = catalog == null ? null : catalog.divide(factor, 8, RoundingMode.HALF_UP);
        var high = catalog == null ? null : catalog.multiply(factor);
        var prices = listings.pcPartPrices(categoryId, excludeId, currency, attributes, 6, 5).stream().sorted().toList();
        int n = prices.size();
        BigDecimal median = n < 3 ? null : quartile(prices, 2);
        Comparison otherCondition = null;
        Comparison older = null;
        if (median != null) {
            var alternative = new HashMap<>(attributes);
            var condition = attributes.get("part_condition");
            alternative.put("part_condition", TextNode.valueOf("Ca nouă".equals(condition.asText()) ? "Bună" : "Ca nouă"));
            otherCondition = comparison(categoryId, excludeId, currency, alternative, 6);
            if (attributes.containsKey("age_months")) {
                // Center the second age window one year later without sharing the +6 month boundary.
                alternative.put("part_condition", condition);
                alternative.put("age_months", IntNode.valueOf(attributes.get("age_months").asInt() + 12));
                older = comparison(categoryId, excludeId, currency, alternative, 5);
            }
        }
        return new PcPartValuationResponse(models.version(category.slug()), catalog, median, currency, n,
                n < 3 ? null : quartile(prices, 1), n < 3 ? null : quartile(prices, 3),
                ron(catalog), ron(low), ron(high), RATE_DATE, otherCondition, older,
                prediction.map(PcPartModels.Prediction::baseUsd).orElse(null), explanations);
    }

    private Comparison comparison(long categoryId, Long excludeId, String currency,
                                  Map<String, JsonNode> specs, int tolerance) {
        var prices = listings.pcPartPrices(categoryId, excludeId, currency, specs, tolerance, 5).stream().sorted().toList();
        if (prices.size() < 3) return null;
        var age = specs.get("age_months");
        return new Comparison(specs.get("part_condition").asText(), age == null ? null : age.intValue(),
                prices.size(), quartile(prices, 2));
    }

    private static BigDecimal ron(BigDecimal usd) {
        return usd == null ? null : usd.multiply(RON_PER_EUR).divide(USD_PER_EUR, 2, RoundingMode.HALF_UP);
    }

    // Linear interpolation at the requested quarter of the sorted sample.
    private static BigDecimal quartile(List<BigDecimal> sorted, int quarter) {
        int position = (sorted.size() - 1) * quarter;
        int i = position / 4;
        BigDecimal fraction = BigDecimal.valueOf(position % 4).divide(BigDecimal.valueOf(4));
        return sorted.get(i).add(sorted.get(i + 1).subtract(sorted.get(i)).multiply(fraction))
                .setScale(2, RoundingMode.HALF_UP);
    }
}
