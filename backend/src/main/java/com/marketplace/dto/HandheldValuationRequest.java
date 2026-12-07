package com.marketplace.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record HandheldValuationRequest(
        @NotBlank @Size(max = 100) String deviceBrand,
        @NotBlank @Size(max = 100) String os,
        @Positive @Digits(integer=5, fraction=6) BigDecimal screenSizeCm,
        @NotNull Boolean supports4g, @NotNull Boolean supports5g,
        @PositiveOrZero @Digits(integer=5, fraction=6) BigDecimal rearCameraMp,
        @PositiveOrZero @Digits(integer=5, fraction=6) BigDecimal frontCameraMp,
        @Positive @Digits(integer=8, fraction=6) BigDecimal storageGb,
        @Positive @Digits(integer=8, fraction=6) BigDecimal ramGb,
        @Positive Integer batteryMah,
        @Positive @Digits(integer=8, fraction=6) BigDecimal weightGrams,
        @Min(1900) @Max(9999) Integer releaseYear,
        @PositiveOrZero Integer daysUsed,
        @Digits(integer=6, fraction=15) BigDecimal normalizedNewPrice) {}
