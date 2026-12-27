package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record AuctionResponse(long listingId, long sellerId, OffsetDateTime startsAt, OffsetDateTime endsAt,
        BigDecimal startingPrice, BigDecimal minimumIncrement,
        BigDecimal currentPrice, String status, Long winnerId, Long highestBidderId, int extensions) {
}
