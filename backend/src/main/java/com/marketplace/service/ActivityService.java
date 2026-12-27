package com.marketplace.service;

import com.marketplace.dto.ListingResponse;
import com.marketplace.dto.NotificationResponse;
import com.marketplace.dto.PersonalAuctionResponse;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.repository.ListingRepository;
import com.marketplace.repository.NotificationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ActivityService {
    private final CurrentUserService currentUser;
    private final ListingRepository listings;
    private final AuctionRepository auctions;
    private final NotificationRepository notifications;

    public ActivityService(CurrentUserService currentUser, ListingRepository listings,
                           AuctionRepository auctions, NotificationRepository notifications) {
        this.currentUser = currentUser;
        this.listings = listings;
        this.auctions = auctions;
        this.notifications = notifications;
    }

    public List<ListingResponse> history(int limit, int offset) {
        return listings.history(currentUser.requireUser().id(), limit, offset);
    }

    @Transactional
    public void remember(long listingId) {
        long userId = currentUser.requireUser().id();
        if (!listings.lockForActivity(listingId)) throw new ResourceNotFoundException("Listing not found");
        listings.remember(userId, listingId, 100, OverviewService.MARKET_ZONE);
    }

    @Transactional
    public void forget(Long listingId) {
        listings.forget(currentUser.requireUser().id(), listingId);
    }

    public List<ListingResponse> favorites(int limit, int offset) {
        return listings.favorites(currentUser.requireUser().id(), limit, offset);
    }

    public List<Long> favoriteIds(List<Long> listingIds) {
        return listings.favoriteIds(currentUser.requireUser().id(), listingIds);
    }

    @Transactional
    public void saveFavorite(long listingId) {
        long userId = currentUser.requireUser().id();
        if (!listings.lockForActivity(listingId)) throw new ResourceNotFoundException("Listing not found");
        listings.saveFavorite(userId, listingId);
    }

    @Transactional
    public void removeFavorite(long listingId) {
        listings.removeFavorite(currentUser.requireUser().id(), listingId);
    }

    public List<PersonalAuctionResponse> myAuctions(PersonalAuctionResponse.Role role, int limit, int offset) {
        return auctions.personal(currentUser.requireUser().id(), role, limit, offset);
    }

    public List<NotificationResponse> inbox(int limit, int offset) {
        return notifications.inbox(currentUser.requireUser().id(), limit, offset);
    }

    public int unreadCount() {
        return notifications.unreadCount(currentUser.requireUser().id());
    }

    @Transactional
    public void markRead(Long id) {
        notifications.markRead(currentUser.requireUser().id(), id);
    }
}
