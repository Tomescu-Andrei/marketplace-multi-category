package com.marketplace.dto;

import java.util.List;

public record RecommendationResponse(ListingResponse listing, List<String> matchingAttributes) {}
