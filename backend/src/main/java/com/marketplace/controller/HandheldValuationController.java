package com.marketplace.controller;

import com.marketplace.dto.HandheldValuationRequest;
import com.marketplace.dto.HandheldValuationResponse;
import com.marketplace.service.HandheldValuationService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/valuations")
public class HandheldValuationController {
    private final HandheldValuationService service;

    public HandheldValuationController(HandheldValuationService service) {
        this.service = service;
    }

    @PostMapping("/handheld")
    @Operation(summary = "Estimate normalized used price for a phone or tablet",
            description = "Numeric inputs are optional. Missing values use training medians. "
                    + "Supply normalizedNewPrice only on the training dataset scale.")
    public HandheldValuationResponse estimate(@Valid @RequestBody HandheldValuationRequest request) {
        return service.estimate(request);
    }
}
