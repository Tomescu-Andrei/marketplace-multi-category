package com.marketplace.service;

import com.marketplace.dto.Discovery.*;
import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.ListingType;
import com.marketplace.model.ListingSimilarity;
import com.marketplace.model.ListingSimilarity.Item;
import com.marketplace.model.LocalPricing;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class DiscoveryService {
    private final ListingRepository repository;
    private final CurrentUserService current;
    private final ListingService listings;
    private final CategoryService categories;
    private final AuctionRepository auctions;
    private final LocalValuationService pricing;

    public DiscoveryService(ListingRepository repository, CurrentUserService current, ListingService listings,
                            CategoryService categories, AuctionRepository auctions, LocalValuationService pricing) {
        this.pricing = pricing;
        this.repository = repository;
        this.current = current;
        this.listings = listings;
        this.categories = categories;
        this.auctions = auctions;
    }

    private record Seed(ListingResponse listing, boolean favorite, double weight) {}
    private record Score(long id, double total, double best, Seed reason) {
        Score merge(Score other) {
            var strongest = best >= other.best ? this : other;
            return new Score(id, total + other.total, strongest.best, strongest.reason);
        }
    }

    public List<Suggestion> recommendations() {
        long user = current.requireUser().id();
        Map<Long, Seed> seeds = new LinkedHashMap<>();
        collect(seeds, repository.favorites(user, 12, 0), user, true);
        collect(seeds, repository.history(user, 15, 0), user, false);
        Map<Long, List<Item>> pools = new HashMap<>();
        Map<Long, Score> scores = new HashMap<>();
        for (var seed : seeds.values()) {
            var row = seed.listing();
            var candidates = pools.computeIfAbsent(row.categoryId(), id -> repository.unseen(user, id));
            var source = new Item(row.id(), row.title(), row.attributes());
            for (var match : ListingSimilarity.rank(source, candidates, 24)) {
                if (match.score() < 0.12) continue;
                double weight = seed.weight() * match.score();
                scores.merge(match.id(), new Score(match.id(), weight, weight, seed), Score::merge);
            }
        }
        var ranked = scores.values().stream().sorted(Comparator.comparingDouble(Score::total).reversed()
                .thenComparing(Score::id, Comparator.reverseOrder())).limit(12).toList();
        var rows = repository.activeByIds(ranked.stream().map(Score::id).toList());
        return ranked.stream().filter(s -> rows.containsKey(s.id()))
                .map(s -> new Suggestion(rows.get(s.id()), s.reason().listing().title(), s.reason().favorite())).toList();
    }

    private static void collect(Map<Long, Seed> seeds, List<ListingResponse> listings, long user, boolean favorite) {
        int position = 0;
        for (var row : listings) {
            if (row.sellerId() == user) continue;
            seeds.putIfAbsent(row.id(), new Seed(row, favorite, (favorite ? 2.5 : 1) / (1 + position++ * 0.2)));
        }
    }

    public Estimate preview(Preview input) {
        var request = input.draft();
        var category = categories.findById(request.categoryId());
        var attrs = ListingService.validateDetails(category, request.currency(), request.attributes(),
                "books".equals(category.slug()) ? Set.of("author") : Set.of());
        return estimate(new Item(0, input.title(), attrs), category.id(), input.listingType(),
                request.currency(), current.requireUser().id(), null);
    }

    public Estimate estimate(long listingId) {
        var listing = listings.findById(listingId);
        BigDecimal bid = listing.listingType() == ListingType.AUCTION
                ? auctions.latestBid(listingId).map(b -> b.amount()).orElse(null) : null;
        return estimate(new Item(listingId, listing.title(), listing.attributes()), listing.categoryId(),
                listing.listingType(), listing.currency(), listing.sellerId(), bid);
    }

    private Estimate estimate(Item item, long category, ListingType type, String currency, long seller, BigDecimal bid) {
        var forecast = pricing.evaluate(item, category, type, currency, seller);
        var result = forecast.result();
        var amount = result.amount();
        if (bid != null && amount != null) amount = amount.max(bid);
        String basis = amount == null ? "INSUFFICIENT_DATA" : switch (forecast.version()) {
            case LocalPricing.ASKING_VERSION -> "ASKING";
            case LocalPricing.CALIBRATED_VERSION -> "CALIBRATED_SALES";
            default -> "SOLD";
        };
        var labels = amount == null ? List.<String>of() : categories.findById(category).attributes().stream()
                .filter(attribute -> result.matches().contains(attribute.code())).map(attribute -> attribute.name()).toList();
        return new Estimate(forecast.version(), type, currency, result.sellers(), amount, bid, basis,
                result.lower(), result.upper(), labels);
    }
}
