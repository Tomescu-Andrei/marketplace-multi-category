package com.marketplace.service;

import com.marketplace.dto.Discovery.*;
import com.marketplace.dto.ListingType;
import com.marketplace.model.ListingSimilarity.Item;
import com.marketplace.model.LocalPricing;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@Transactional(readOnly = true)
public class DiscoveryService {
    private final ListingRepository repository;
    private final CurrentUserService current;
    private final ListingService listings;
    private final CategoryService categories;
    private final AuctionRepository auctions;

    public DiscoveryService(ListingRepository repository, CurrentUserService current, ListingService listings,
                            CategoryService categories, AuctionRepository auctions) {
        this.repository = repository;
        this.current = current;
        this.listings = listings;
        this.categories = categories;
        this.auctions = auctions;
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
        var sales = repository.sales(category, type, currency, seller);
        var result = LocalPricing.predict(item, sales, OffsetDateTime.now());
        var amount = result.amount();
        if (bid != null && amount != null) amount = amount.max(bid);
        return new Estimate(LocalPricing.VERSION, type, currency, result.sellers(), amount, bid);
    }
}
