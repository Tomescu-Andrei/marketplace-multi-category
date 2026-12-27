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
    private static final int PAGE_SIZE = 8;
    private final OverviewRepository overview;
    private final ListingRepository listings;
    private final CurrentUserService current;

    public OverviewService(OverviewRepository overview, ListingRepository listings, CurrentUserService current) {
        this.overview = overview;
        this.listings = listings;
        this.current = current;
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

    public Dashboard dashboard(int days, int offset) {
        long user = current.requireUser().id();
        var now = OffsetDateTime.now(MARKET_ZONE);
        var today = now.toLocalDate();
        var first = today.minusDays(days - 1L);
        var start = first.atStartOfDay(MARKET_ZONE).toOffsetDateTime();
        var views = overview.views(user, first, today);
        var sales = overview.sales(user, start, now, MARKET_ZONE.getId());
        var series = first.datesUntil(today.plusDays(1))
                .map(day -> new Day(day, views.getOrDefault(day, 0L), sales.getOrDefault(day, 0))).toList();
        var rows = overview.performance(user, first, today, PAGE_SIZE + 1, offset);
        return new Dashboard(overview.personal(user, now), overview.active(user), overview.saved(user),
                series, overview.revenue(user, start, now), rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }
}
