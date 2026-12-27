package com.marketplace.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public final class Discovery {
    private Discovery() {}

    public record Preview(@NotNull @Valid ValuationPreviewRequest draft, @NotNull ListingType listingType,
                          @NotBlank @Size(max = 200) String title) {}
    public record Estimate(String model, ListingType listingType, String currency, int sellerCount,
                           BigDecimal amount, BigDecimal currentBid) {}
}
