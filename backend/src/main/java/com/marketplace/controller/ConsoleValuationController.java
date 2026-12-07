package com.marketplace.controller;

import com.marketplace.service.ConsoleValuationService;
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
}
