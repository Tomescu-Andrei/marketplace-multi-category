package com.marketplace.controller;

import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.service.ConsoleValuationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/valuations/console")
public class ConsoleValuationController {
    private final ConsoleValuationService service;
    public ConsoleValuationController(ConsoleValuationService service) { this.service = service; }
    @PostMapping("/{listingId}")
    public ConsoleValuationService.Estimate estimate(@PathVariable long listingId) {
        return service.estimate(listingId);
    }

    @PostMapping("/preview")
    public ConsoleValuationService.Estimate preview(@Valid @RequestBody ValuationPreviewRequest request) {
        return service.preview(request);
    }
}
