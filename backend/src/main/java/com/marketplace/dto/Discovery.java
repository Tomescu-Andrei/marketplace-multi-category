package com.marketplace.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public final class Discovery {
    private Discovery() {}

    public record Suggestion(ListingResponse listing, String basedOn, boolean favorite) {}
    public record Preview(@NotNull @Valid ValuationPreviewRequest draft, @NotNull ListingType listingType,
                          @NotBlank @Size(max = 200) String title) {}
    public record Estimate(String model, ListingType listingType, String currency, int sellerCount,
                           BigDecimal amount, BigDecimal currentBid, String basis, BigDecimal lowerQuartile,
                           BigDecimal upperQuartile, java.util.List<String> matchingAttributes) {}
}
