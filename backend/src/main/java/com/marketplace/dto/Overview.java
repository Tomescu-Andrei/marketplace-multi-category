package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class Overview {
    private Overview() {}

    public record Category(long id, String slug, String name, int active) {}
    public record Auction(long id, BigDecimal currentPrice, OffsetDateTime endsAt, int bids) {}
    public record Featured(ListingResponse listing, BigDecimal currentPrice, OffsetDateTime endsAt, int bids) {}
    public record Home(List<Category> categories, List<Featured> auctions, List<ListingResponse> latest) {}
}
