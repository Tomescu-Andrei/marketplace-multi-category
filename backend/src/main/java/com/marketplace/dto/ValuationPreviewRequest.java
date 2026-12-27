package com.marketplace.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;

import java.util.Map;

public record ValuationPreviewRequest(
        @NotNull @Positive Long categoryId,
        @Positive Long listingId,
        @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
        @NotNull @Size(max = 100) Map<@NotBlank @Size(max = 100) String, JsonNode> attributes) {}
