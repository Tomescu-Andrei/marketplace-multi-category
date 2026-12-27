package com.marketplace.controller;

import com.marketplace.dto.ValuationPreviewRequest;
import com.marketplace.service.BookValuationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/valuations/book")
public class BookValuationController {
    private final BookValuationService service;
    public BookValuationController(BookValuationService service) { this.service = service; }
    @PostMapping("/{listingId}")
    public BookValuationService.Estimate estimate(@PathVariable long listingId) {
        return service.estimate(listingId);
    }

    @PostMapping("/preview")
    public BookValuationService.Estimate preview(@Valid @RequestBody ValuationPreviewRequest request) {
        return service.preview(request);
    }
}
