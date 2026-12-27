package com.marketplace.service;

import com.marketplace.dto.ListingType;
import com.marketplace.model.ListingSimilarity.Item;
import com.marketplace.model.LocalPricing;
import com.marketplace.model.PcPartModels;
import com.marketplace.repository.CategoryRepository;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Service
@Transactional(readOnly = true)
public class LocalValuationService {
    private final ListingRepository repository;
    private final CategoryRepository categories;
    private final PcPartModels pcModels;

    public LocalValuationService(ListingRepository repository, CategoryRepository categories, PcPartModels pcModels) {
        this.repository = repository;
        this.categories = categories;
        this.pcModels = pcModels;
    }

    public record Forecast(String version, LocalPricing.Result result, long inferenceMicros) {}

    public Forecast evaluate(Item item, long category, ListingType type, String currency, long seller) {
        var sales = repository.sales(category, type, currency, seller);
        var now = OffsetDateTime.now();
        long start = System.nanoTime();
        var sold = LocalPricing.predict(item, sales, now);
        long elapsed = System.nanoTime() - start;
        if (sold.amount() == null && "RON".equals(currency) && sales.size() >= 5
                && item.attributes().containsKey("part_condition")) {
            String slug = categories.findById(category).orElseThrow().slug();
            if (pcModels.supports(slug)) {
                start = System.nanoTime();
                var calibrated = LocalPricing.calibrateRon(item, sales, now, i -> pcModels.catalogUsd(slug, i.attributes()));
                elapsed += System.nanoTime() - start;
                if (calibrated.isPresent()) {
                    return new Forecast(LocalPricing.CALIBRATED_VERSION, calibrated.get(), elapsed / 1000);
                }
            }
        }
        if (sold.amount() == null && type == ListingType.FIXED_PRICE) {
            var offers = repository.askingPrices(category, currency, seller);
            start = System.nanoTime();
            var active = LocalPricing.predict(item, offers, now);
            elapsed += System.nanoTime() - start;
            if (active.amount() != null) return new Forecast(LocalPricing.ASKING_VERSION, active, elapsed / 1000);
            if (active.sellers() > sold.sellers()) sold = active;
        }
        return new Forecast(LocalPricing.VERSION, sold, elapsed / 1000);
    }
}
