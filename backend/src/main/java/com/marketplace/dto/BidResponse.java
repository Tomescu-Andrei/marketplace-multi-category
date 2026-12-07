package com.marketplace.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record BidResponse(long id, long listingId, long bidderId, BigDecimal amount, OffsetDateTime createdAt) {
}
