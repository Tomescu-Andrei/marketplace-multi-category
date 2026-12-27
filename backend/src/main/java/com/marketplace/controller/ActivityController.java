package com.marketplace.controller;

import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.NotificationResponse;
import com.marketplace.dto.PersonalAuctionResponse;
import com.marketplace.service.ActivityService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@SecurityRequirement(name = "sessionCookie")
@Tag(name = "Account activity", description = "Private to the signed-in user. Writes require X-CSRF-TOKEN.")
public class ActivityController {
    private final ActivityService service;

    public ActivityController(ActivityService service) {
        this.service = service;
    }

    @GetMapping("/favorites")
    public List<ListingResponse> favorites(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                           @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.favorites(limit, offset);
    }

    @GetMapping("/favorites/ids")
    public List<Long> favoriteIds(@RequestParam @Size(min = 1, max = 100) List<@Positive Long> listingIds) {
        return service.favoriteIds(listingIds);
    }

    @PutMapping("/favorites/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void saveFavorite(@PathVariable @Positive long listingId) {
        service.saveFavorite(listingId);
    }

    @DeleteMapping("/favorites/{listingId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeFavorite(@PathVariable @Positive long listingId) {
        service.removeFavorite(listingId);
    }

    @GetMapping("/auctions/mine")
    public List<PersonalAuctionResponse> myAuctions(
            @RequestParam(defaultValue = "ALL") PersonalAuctionResponse.Role role,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.myAuctions(role, limit, offset);
    }

    @GetMapping("/notifications")
    public List<NotificationResponse> inbox(@RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
                                            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return service.inbox(limit, offset);
    }

    @GetMapping("/notifications/unread-count")
    public int unreadCount() {
        return service.unreadCount();
    }

    @PutMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable @Positive long id) {
        service.markRead(id);
    }

    @PutMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead() {
        service.markRead(null);
    }
}
