package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public final class Overview {
    private Overview() {}

    public record Category(long id, String slug, String name, Long parentId, int active) {}
    public record Auction(long id, BigDecimal currentPrice, OffsetDateTime endsAt, int bids) {}
    public record Featured(ListingResponse listing, BigDecimal currentPrice, OffsetDateTime endsAt, int bids) {}
    public record Home(List<Category> categories, List<Featured> auctions, List<ListingResponse> latest) {}

    public record Personal(int favorites, int unreadMessages, int participating) {}
    public record Day(LocalDate date, long views, int sales) {}
    public record Revenue(String currency, BigDecimal total, int sales) {}
    public record Performance(long id, String title, String status, String listingType, long views,
                              int favorites, int conversations, int bids, BigDecimal finalPrice, String currency) {}
    public record Dashboard(Personal personal, int active, int saved, List<Day> days,
                            List<Revenue> revenue, List<Performance> listings, boolean hasMore) {}
}
