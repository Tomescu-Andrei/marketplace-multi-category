package com.marketplace.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CreateAuctionRequest(
        @NotNull @Schema(example = "2026-12-05T12:00:00Z") OffsetDateTime startsAt,
        @NotNull @Schema(example = "2026-12-07T12:00:00Z") OffsetDateTime endsAt,
        @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal startingPrice,
        @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal reservePrice,
        @NotNull @DecimalMin("0.01") @Digits(integer = 12, fraction = 2) BigDecimal minimumIncrement) {
}
