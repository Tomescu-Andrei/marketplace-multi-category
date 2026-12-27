package com.marketplace.service;

import com.marketplace.dto.ListingSort;
import com.marketplace.dto.Overview.*;
import com.marketplace.repository.ListingRepository;
import com.marketplace.repository.OverviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class OverviewService {
    static final ZoneId MARKET_ZONE = ZoneId.of("Europe/Bucharest");
    private final OverviewRepository overview;
    private final ListingRepository listings;

    public OverviewService(OverviewRepository overview, ListingRepository listings) {
        this.overview = overview;
        this.listings = listings;
    }

    public Home home() {
        var auctions = overview.popular(OffsetDateTime.now());
        var items = listings.activeByIds(auctions.stream().map(Auction::id).toList());
        var featured = auctions.stream().filter(a -> items.containsKey(a.id()))
                .map(a -> new Featured(items.get(a.id()), a.currentPrice(), a.endsAt(), a.bids())).toList();
        var latest = listings.search(12, 0, null, null, null, null, ListingSort.NEWEST, List.of())
                .stream().filter(item -> !items.containsKey(item.id())).limit(8).toList();
        return new Home(overview.categories(), featured, latest);
    }
}
