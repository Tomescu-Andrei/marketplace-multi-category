package com.marketplace.controller;

import com.marketplace.dto.PcPartValuationResponse;
import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.service.PcPartValuationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PcPartValuationController {
    private final PcPartValuationService service;

    public PcPartValuationController(PcPartValuationService service) {
        this.service = service;
    }

    @PostMapping("/api/v1/valuations/pc-part/{listingId}")
    public PcPartValuationResponse estimate(@PathVariable long listingId) {
        return service.estimate(listingId);
    }

    @PostMapping("/api/v1/valuations/pc-part/preview")
    public PcPartValuationResponse preview(@Valid @RequestBody ValuationPreviewRequest request) {
        return service.preview(request);
    }
}
