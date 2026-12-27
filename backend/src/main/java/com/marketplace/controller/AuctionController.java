package com.marketplace.controller;

import com.marketplace.dto.AuctionResponse;
import com.marketplace.dto.BidResponse;
import com.marketplace.dto.BidLimit;
import com.marketplace.dto.CreateAuctionRequest;
import com.marketplace.dto.PlaceBidRequest;
import com.marketplace.service.AuctionService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/listings/{listingId}/auction")
public class AuctionController {
    private final AuctionService service;
    public AuctionController(AuctionService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AuctionResponse create(@PathVariable @Positive long listingId, @RequestBody @Valid CreateAuctionRequest request) {
        return service.create(listingId, request);
    }

    @GetMapping
    public AuctionResponse get(@PathVariable @Positive long listingId) { return service.get(listingId); }

    @GetMapping("/bids")
    public List<BidResponse> history(@PathVariable @Positive long listingId) { return service.history(listingId); }

    @PostMapping("/bids")
    @ResponseStatus(HttpStatus.CREATED)
    public BidResponse bid(@PathVariable @Positive long listingId, @RequestBody @Valid PlaceBidRequest request) {
        return service.placeBid(listingId, request.amount());
    }

    @PostMapping("/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable @Positive long listingId) { service.cancel(listingId); }

    @GetMapping("/limit")
    public BidLimit limit(@PathVariable @Positive long listingId) {
        return service.limit(listingId);
    }

    @PutMapping("/limit")
    public BidLimit raiseLimit(@PathVariable @Positive long listingId, @RequestBody @Valid PlaceBidRequest request) {
        return service.raiseLimit(listingId, request.amount());
    }
}
