package com.marketplace.service;

import com.marketplace.dto.AuctionResponse;
import com.marketplace.dto.BidResponse;
import com.marketplace.dto.BidLimit;
import com.marketplace.dto.CreateAuctionRequest;
import com.marketplace.exception.AuctionConflictException;
import com.marketplace.exception.InvalidAuctionException;
import com.marketplace.exception.ResourceNotFoundException;
import com.marketplace.repository.AuctionRepository;
import com.marketplace.repository.ListingRepository;
import com.marketplace.repository.NotificationRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class AuctionService {
    private final AuctionRepository auctions;
    private final ListingRepository listings;
    private final CurrentUserService currentUser;
    private final AuctionSocketHub socketHub;
    private final NotificationRepository notifications;

    public AuctionService(AuctionRepository auctions, ListingRepository listings, CurrentUserService currentUser,
            AuctionSocketHub socketHub, NotificationRepository notifications) {
        this.auctions = auctions;
        this.listings = listings;
        this.currentUser = currentUser;
        this.socketHub = socketHub;
        this.notifications = notifications;
    }

    @Transactional
    public AuctionResponse create(long listingId, CreateAuctionRequest request) {
        long sellerId = currentUser.requireUser().id();
        var listing = listings.findById(listingId).orElseThrow(() -> missingAuction());
        if (listing.sellerId() != sellerId) throw missingAuction();
        if (listing.listingType() != com.marketplace.dto.ListingType.AUCTION || !"ACTIVE".equals(listing.status())) {
            throw new InvalidAuctionException("listingId", "Select an active AUCTION listing before configuring it.");
        }
        if (auctions.exists(listingId)) throw new AuctionConflictException("Auction terms already exist for this listing.");
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        if (!request.endsAt().isAfter(now)) throw new InvalidAuctionException("endsAt", "Auction end time must be in the future.");
        if (!request.endsAt().isAfter(request.startsAt())) throw new InvalidAuctionException("endsAt", "Auction must end after it starts.");
        if (request.startsAt().isBefore(now.minusSeconds(5))) throw new InvalidAuctionException("startsAt", "Auction start time cannot be in the past.");
        if (Duration.between(now, request.startsAt()).compareTo(Duration.ofDays(30)) > 0
                || Duration.between(request.startsAt(), request.endsAt()).compareTo(Duration.ofDays(30)) > 0) {
            throw new InvalidAuctionException("endsAt", "Auction start and duration must be within 30 days.");
        }
        if (request.reservePrice() != null && request.reservePrice().compareTo(request.startingPrice()) < 0) {
            throw new InvalidAuctionException("reservePrice", "Reserve price must be at least the starting price.");
        }
        return toResponse(auctions.create(listingId, sellerId, request.startsAt(), request.endsAt(),
                request.startingPrice(), request.reservePrice(), request.minimumIncrement(),
                request.startsAt().isAfter(now) ? "SCHEDULED" : "OPEN"));
    }

    @Transactional
    public AuctionResponse get(long listingId) {
        advanceLifecycle(listingId);
        return auctions.findByListingId(listingId).orElseThrow(this::missingAuction);
    }

    @Transactional
    public List<BidResponse> history(long listingId) {
        advanceLifecycle(listingId);
        if (!auctions.exists(listingId)) throw missingAuction();
        return auctions.listBids(listingId);
    }

    @Transactional
    public BidResponse placeBid(long listingId, BigDecimal amount) {
        return compete(listingId, amount, false);
    }

    public BidLimit limit(long listingId) {
        long userId = currentUser.requireUser().id();
        if (!auctions.exists(listingId)) throw missingAuction();
        return new BidLimit(auctions.maximum(listingId, userId));
    }

    @Transactional
    public BidLimit raiseLimit(long listingId, BigDecimal amount) {
        compete(listingId, amount, true);
        return new BidLimit(amount);
    }

    private BidResponse compete(long listingId, BigDecimal amount, boolean automatic) {
        long bidderId = currentUser.requireUser().id();
        var auction = auctions.lockByListingId(listingId).orElseThrow(this::missingAuction);
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        transitionIfDue(auction, now);
        auction = auctions.lockByListingId(listingId).orElseThrow(this::missingAuction);
        if (!"OPEN".equals(auction.getStatus())) throw new AuctionConflictException("Auction is not open for bidding.");
        if (auction.getSellerId() == bidderId) throw new AuctionConflictException("Sellers cannot bid on their own auction.");
        var latest = auctions.latestBid(listingId);
        var minimumIncrement = auction.getMinimumIncrement();
        var startingPrice = auction.getStartingPrice();
        var minimum = latest.map(bid -> bid.amount().add(minimumIncrement)).orElse(startingPrice);
        if (amount.compareTo(minimum) < 0) {
            throw new AuctionConflictException("Bid must be at least " + minimum.toPlainString() + ".");
        }
        boolean leading = latest.isPresent() && latest.get().bidderId() == bidderId;
        if (automatic) {
            var old = auctions.maximum(listingId, bidderId);
            if (old != null && amount.compareTo(old) <= 0) {
                throw new AuctionConflictException("The private limit can only increase.");
            }
            auctions.saveLimit(listingId, bidderId, amount);
            // Raising an uncontested limit must never move the price or deadline.
            if (leading) return latest.orElseThrow();
        }

        long leader = bidderId;
        var price = automatic ? minimum : amount;
        if (latest.isPresent() && !leading) {
            var incumbent = latest.get();
            var ceiling = auctions.maximum(listingId, incumbent.bidderId());
            if (ceiling != null && ceiling.compareTo(incumbent.amount()) > 0) {
                if (ceiling.compareTo(amount) >= 0) {
                    // The incumbent has priority on an exact tie. Publish only actual prices.
                    leader = incumbent.bidderId();
                    price = ceiling.min(amount.add(minimumIncrement));
                    if (!automatic && amount.compareTo(price) < 0) auctions.createBid(listingId, bidderId, amount);
                } else if (automatic) {
                    price = amount.min(ceiling.add(minimumIncrement));
                }
            }
        }
        var bid = auctions.createBid(listingId, leader, price);
        boolean extend = auction.getExtensions() < 10 && !auction.getEndsAt().isAfter(now.plusSeconds(30));
        auctions.accept(auction, price, extend);
        if (latest.isPresent() && !leading) {
            notifications.add(leader == bidderId ? latest.get().bidderId() : bidderId, bid.id(), "OUTBID");
        }
        var refreshed = auctions.findByListingId(listingId).orElseThrow(this::missingAuction);
        publishAfterCommit(listingId, "bid", refreshed, bid);
        return bid;
    }

    @Transactional
    public void cancel(long listingId) {
        long sellerId = currentUser.requireUser().id();
        var auction = auctions.lockByListingId(listingId).orElseThrow(this::missingAuction);
        if (auction.getSellerId() != sellerId) throw missingAuction();
        if (!"SCHEDULED".equals(auction.getStatus()) || !auction.getStartsAt().isAfter(OffsetDateTime.now(ZoneOffset.UTC))) {
            throw new AuctionConflictException("Only a scheduled auction without bids can be cancelled.");
        }
        auctions.setStatus(listingId, "CANCELLED");
        auctions.setListingStatus(listingId, "CLOSED");
        var refreshed = auctions.findByListingId(listingId).orElseThrow(this::missingAuction);
        publishAfterCommit(listingId, "status", refreshed, null);
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void processDueAuctions() {
        var now = OffsetDateTime.now(ZoneOffset.UTC);
        for (Long listingId : auctions.findDue(now)) advanceLifecycle(listingId);
    }

    @Transactional
    public void advanceLifecycle(long listingId) {
        var auction = auctions.lockByListingId(listingId).orElse(null);
        if (auction != null) transitionIfDue(auction, OffsetDateTime.now(ZoneOffset.UTC));
    }

    private void transitionIfDue(com.marketplace.jooq.tables.records.AuctionsRecord auction, OffsetDateTime now) {
        long listingId = auction.getListingId();
        String status = auction.getStatus();
        boolean opened = false;
        if ("SCHEDULED".equals(status) && !now.isBefore(auction.getStartsAt())) {
            auctions.setStatus(listingId, "OPEN");
            auction = auctions.lockByListingId(listingId).orElseThrow(this::missingAuction);
            status = auction.getStatus();
            opened = true;
        }
        if ("OPEN".equals(status) && !now.isBefore(auction.getEndsAt())) {
            var highest = auctions.latestBid(listingId);
            var reservePrice = auction.getReservePrice();
            Long winner = highest.filter(bid -> reservePrice == null
                    || bid.amount().compareTo(reservePrice) >= 0)
                    .map(BidResponse::bidderId).orElse(null);
            auctions.finish(listingId, "ENDED", winner);
            if (winner != null) notifications.add(winner, highest.orElseThrow().id(), "WON");
            if (winner == null) auctions.setListingStatus(listingId, "CLOSED");
            else listings.recordSale(listingId, highest.orElseThrow().amount());
            var refreshed = auctions.findByListingId(listingId).orElseThrow(this::missingAuction);
            publishAfterCommit(listingId, "status", refreshed, highest.orElse(null));
        } else if (opened && "OPEN".equals(status)) {
            var refreshed = auctions.findByListingId(listingId).orElseThrow(this::missingAuction);
            publishAfterCommit(listingId, "status", refreshed, null);
        }
    }

    private void publishAfterCommit(long listingId, String type, Object auction, Object bid) {
        Runnable publish = () -> socketHub.publish(listingId, type, auction, bid);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            publish.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { publish.run(); }
        });
    }

    private AuctionResponse toResponse(com.marketplace.jooq.tables.records.AuctionsRecord row) {
        return auctions.findByListingId(row.getListingId()).orElseThrow(this::missingAuction);
    }

    private ResourceNotFoundException missingAuction() {
        return new ResourceNotFoundException("Auction was not found or is not available to this account.");
    }
}
