package com.marketplace.controller;

import com.marketplace.dto.Discovery.*;
import com.marketplace.service.DiscoveryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class DiscoveryController {
    private final DiscoveryService service;

    public DiscoveryController(DiscoveryService service) { this.service = service; }

    @GetMapping("/recommendations")
    public List<Suggestion> recommendations() { return service.recommendations(); }

    @PostMapping("/valuations/local/preview")
    public Estimate preview(@RequestBody @Valid Preview request) { return service.preview(request); }

    @PostMapping("/valuations/local/{listingId}")
    public Estimate estimate(@PathVariable @Positive long listingId) { return service.estimate(listingId); }
}
