package com.marketplace.repository;

import com.marketplace.dto.AuctionResponse;
import com.marketplace.dto.BidResponse;
import com.marketplace.dto.PersonalAuctionResponse;
import com.marketplace.jooq.tables.records.AuctionsRecord;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static com.marketplace.jooq.Tables.AUCTIONS;
import static com.marketplace.jooq.Tables.BIDS;
import static com.marketplace.jooq.Tables.BID_LIMITS;
import static com.marketplace.jooq.Tables.LISTINGS;
import static org.jooq.impl.DSL.*;

@Repository
public class AuctionRepository {
    private final DSLContext dsl;

    public AuctionRepository(DSLContext dsl) { this.dsl = dsl; }

    public AuctionsRecord create(long listingId, long sellerId, OffsetDateTime startsAt, OffsetDateTime endsAt,
            BigDecimal startingPrice, BigDecimal reservePrice, BigDecimal minimumIncrement, String status) {
        return dsl.insertInto(AUCTIONS)
                .set(AUCTIONS.LISTING_ID, listingId).set(AUCTIONS.SELLER_ID, sellerId)
                .set(AUCTIONS.STARTS_AT, startsAt).set(AUCTIONS.ENDS_AT, endsAt)
                .set(AUCTIONS.STARTING_PRICE, startingPrice).set(AUCTIONS.RESERVE_PRICE, reservePrice)
                .set(AUCTIONS.MINIMUM_INCREMENT, minimumIncrement).set(AUCTIONS.STATUS, status)
                .returning().fetchSingle();
    }

    public List<PersonalAuctionResponse> personal(long userId, PersonalAuctionResponse.Role role, int limit, int offset) {
        var mine = select(BIDS.LISTING_ID, max(BIDS.AMOUNT).as("my_bid"))
                .from(BIDS).where(BIDS.BIDDER_ID.eq(userId)).groupBy(BIDS.LISTING_ID).asTable("mine");
        var myBid = mine.field("my_bid", BigDecimal.class);
        var selling = AUCTIONS.SELLER_ID.eq(userId);
        var filter = switch (role) {
            case SELLER -> selling;
            case BIDDER -> myBid.isNotNull().or(BID_LIMITS.MAXIMUM.isNotNull());
            case ALL -> selling.or(myBid.isNotNull()).or(BID_LIMITS.MAXIMUM.isNotNull());
        };
        var bidCount = field(selectCount().from(BIDS).where(BIDS.LISTING_ID.eq(AUCTIONS.LISTING_ID)));
        var active = AUCTIONS.STATUS.in("OPEN", "SCHEDULED");
        return dsl.select(AUCTIONS.LISTING_ID, LISTINGS.TITLE, LISTINGS.CURRENCY, AUCTIONS.SELLER_ID,
                        AUCTIONS.STATUS, AUCTIONS.STARTS_AT, AUCTIONS.ENDS_AT, AUCTIONS.STARTING_PRICE,
                        AUCTIONS.CURRENT_PRICE, myBid, bidCount, AUCTIONS.WINNER_ID)
                .from(AUCTIONS).join(LISTINGS).on(LISTINGS.ID.eq(AUCTIONS.LISTING_ID))
                .leftJoin(mine).on(mine.field(BIDS.LISTING_ID).eq(AUCTIONS.LISTING_ID))
                .leftJoin(BID_LIMITS).on(BID_LIMITS.LISTING_ID.eq(AUCTIONS.LISTING_ID).and(BID_LIMITS.BIDDER_ID.eq(userId)))
                .where(filter)
                .orderBy(when(active, AUCTIONS.ENDS_AT).asc().nullsLast(), AUCTIONS.ENDS_AT.desc(), AUCTIONS.LISTING_ID.desc())
                .limit(limit).offset(offset)
                .fetch(org.jooq.Records.mapping(PersonalAuctionResponse::new));
    }

    public Optional<AuctionResponse> findByListingId(long listingId) {
        return dsl.selectFrom(AUCTIONS).where(AUCTIONS.LISTING_ID.eq(listingId))
                .fetchOptional(row -> toResponse(row, latestBid(listingId)));
    }

    public Optional<AuctionsRecord> lockByListingId(long listingId) {
        return dsl.selectFrom(AUCTIONS).where(AUCTIONS.LISTING_ID.eq(listingId)).forUpdate().fetchOptional();
    }

    public boolean exists(long listingId) {
        return dsl.fetchExists(dsl.selectOne().from(AUCTIONS).where(AUCTIONS.LISTING_ID.eq(listingId)));
    }

    public void setStatus(long listingId, String status) {
        dsl.update(AUCTIONS).set(AUCTIONS.STATUS, status).where(AUCTIONS.LISTING_ID.eq(listingId)).execute();
    }

    public void finish(long listingId, String status, Long winnerId) {
        dsl.update(AUCTIONS).set(AUCTIONS.STATUS, status).set(AUCTIONS.WINNER_ID, winnerId)
                .where(AUCTIONS.LISTING_ID.eq(listingId)).execute();
    }

    public BigDecimal maximum(long listingId, long bidderId) {
        return dsl.select(BID_LIMITS.MAXIMUM).from(BID_LIMITS)
                .where(BID_LIMITS.LISTING_ID.eq(listingId), BID_LIMITS.BIDDER_ID.eq(bidderId))
                .fetchOne(BID_LIMITS.MAXIMUM);
    }

    public void saveLimit(long listingId, long bidderId, BigDecimal maximum) {
        dsl.insertInto(BID_LIMITS).set(BID_LIMITS.LISTING_ID, listingId).set(BID_LIMITS.BIDDER_ID, bidderId)
                .set(BID_LIMITS.MAXIMUM, maximum).onConflict(BID_LIMITS.LISTING_ID, BID_LIMITS.BIDDER_ID)
                .doUpdate().set(BID_LIMITS.MAXIMUM, maximum).execute();
    }

    public void accept(AuctionsRecord row, BigDecimal price, boolean extend) {
        dsl.update(AUCTIONS).set(AUCTIONS.CURRENT_PRICE, price)
                .set(AUCTIONS.ENDS_AT, extend ? row.getEndsAt().plusSeconds(60) : row.getEndsAt())
                .set(AUCTIONS.EXTENSIONS, row.getExtensions() + (extend ? 1 : 0))
                .where(AUCTIONS.LISTING_ID.eq(row.getListingId())).execute();
    }

    public Optional<BidResponse> latestBid(long listingId) {
        return dsl.selectFrom(BIDS).where(BIDS.LISTING_ID.eq(listingId))
                .orderBy(BIDS.AMOUNT.desc(), BIDS.ID.desc()).limit(1)
                .fetchOptional(row -> new BidResponse(row.getId(), row.getListingId(), row.getBidderId(),
                        row.getAmount(), row.getCreatedAt()));
    }

    public List<BidResponse> listBids(long listingId) {
        return dsl.selectFrom(BIDS).where(BIDS.LISTING_ID.eq(listingId))
                .orderBy(BIDS.ID.desc())
                .fetch(row -> new BidResponse(row.getId(), row.getListingId(), row.getBidderId(),
                        row.getAmount(), row.getCreatedAt()));
    }

    public BidResponse createBid(long listingId, long bidderId, BigDecimal amount) {
        return dsl.insertInto(BIDS).set(BIDS.LISTING_ID, listingId).set(BIDS.BIDDER_ID, bidderId)
                .set(BIDS.AMOUNT, amount).set(BIDS.CREATED_AT, OffsetDateTime.now()).returning()
                .fetchOne(row -> new BidResponse(row.getId(), row.getListingId(), row.getBidderId(),
                        row.getAmount(), row.getCreatedAt()));
    }

    public List<Long> findDue(OffsetDateTime now) {
        return dsl.select(AUCTIONS.LISTING_ID).from(AUCTIONS)
                .where(AUCTIONS.STATUS.eq("SCHEDULED").and(AUCTIONS.STARTS_AT.le(now))
                        .or(AUCTIONS.STATUS.eq("OPEN").and(AUCTIONS.ENDS_AT.le(now))))
                .fetch(AUCTIONS.LISTING_ID);
    }

    public void setListingStatus(long listingId, String status) {
        dsl.update(com.marketplace.jooq.Tables.LISTINGS)
                .set(com.marketplace.jooq.Tables.LISTINGS.STATUS, status)
                .where(com.marketplace.jooq.Tables.LISTINGS.ID.eq(listingId)).execute();
    }

    private AuctionResponse toResponse(AuctionsRecord row, Optional<BidResponse> latest) {
        return new AuctionResponse(row.getListingId(), row.getSellerId(), row.getStartsAt(), row.getEndsAt(),
                row.getStartingPrice(), row.getMinimumIncrement(), row.getCurrentPrice(),
                row.getStatus(), row.getWinnerId(), latest.map(BidResponse::bidderId).orElse(null), row.getExtensions());
    }
}
