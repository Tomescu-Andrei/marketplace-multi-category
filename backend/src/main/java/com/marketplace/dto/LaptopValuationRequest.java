package com.marketplace.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;

public record LaptopValuationRequest(
        @NotBlank @Size(max=100) String brand, @NotBlank @Size(max=100) String model,
        @NotBlank @Size(max=100) String cpu, @NotNull @Positive Integer ramGb,
        @NotNull @Positive Integer storageGb, @Size(max=100) String storageType,
        @Size(max=100) String gpu, @NotNull @Positive @Digits(integer=2,fraction=3) BigDecimal screenInches,
        @NotNull Boolean touchscreen) {}
