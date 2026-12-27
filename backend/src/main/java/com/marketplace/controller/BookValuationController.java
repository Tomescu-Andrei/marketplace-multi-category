package com.marketplace.controller;

import com.marketplace.service.BookValuationService;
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
}
