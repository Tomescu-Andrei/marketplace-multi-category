package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PersonalAuctionResponse(long listingId, String title, String currency, long sellerId,
                                      String status, OffsetDateTime startsAt, OffsetDateTime endsAt,
                                      BigDecimal startingPrice, BigDecimal currentPrice, BigDecimal myBid,
                                      int bidCount, Long winnerId) {
    public enum Role { ALL, SELLER, BIDDER }
}
