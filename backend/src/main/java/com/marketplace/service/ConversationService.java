package com.marketplace.service;

import com.marketplace.dto.Trading.*;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.repository.ConversationRepository;
import com.marketplace.repository.ListingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ConversationService {
    private final ConversationRepository threads;
    private final ListingRepository listings;
    private final AuctionRepository auctions;
    private final CurrentUserService current;

    public ConversationService(ConversationRepository threads, ListingRepository listings,
                               AuctionRepository auctions, CurrentUserService current) {
        this.threads = threads;
        this.listings = listings;
        this.auctions = auctions;
        this.current = current;
    }

    public Profile profile(long id, int offset) {
        return new Profile(threads.seller(id).orElseThrow(this::missing), listings.sellerOffers(id, 21, offset));
    }

    @Transactional
    public Message start(long listingId, Text text) {
        long user = current.requireUser().id();
        if (!listings.lockForActivity(listingId)) throw missing();
        var listing = listings.findById(listingId).orElseThrow(this::missing);
        if (listing.sellerId() == user) throw missing();
        if (!"ACTIVE".equals(listing.status()) && !auctions.findByListingId(listingId)
                .map(auction -> Long.valueOf(user).equals(auction.winnerId())).orElse(false)) throw missing();
        return threads.send(threads.open(listingId, user), user, text.body().strip());
    }

    public List<ThreadInfo> inbox(int offset) {
        return threads.threads(current.requireUser().id(), null, offset);
    }

    public ThreadPage messages(long id, Long before) {
        var info = threads.threads(current.requireUser().id(), id, 0).stream().findFirst().orElseThrow(this::missing);
        return new ThreadPage(info, threads.page(id, before));
    }

    @Transactional
    public Message reply(long id, Text text) {
        long user = current.requireUser().id();
        if (!threads.lock(id, user)) throw missing();
        return threads.send(id, user, text.body().strip());
    }

    @Transactional
    public void read(long id, long through) {
        long user = current.requireUser().id();
        if (!threads.lock(id, user)) throw missing();
        threads.read(id, user, through);
    }

    private ResourceNotFoundException missing() {
        return new ResourceNotFoundException("Resursa nu este disponibilă.");
    }
}
