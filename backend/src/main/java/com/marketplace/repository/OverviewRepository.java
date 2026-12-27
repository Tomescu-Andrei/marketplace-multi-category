package com.marketplace.repository;

import com.marketplace.dto.Overview.*;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static com.marketplace.jooq.Tables.*;
import static org.jooq.impl.DSL.*;

@Repository
public class OverviewRepository {
    private final DSLContext dsl;

    public OverviewRepository(DSLContext dsl) { this.dsl = dsl; }

    public List<Category> categories() {
        var child = CATEGORIES.as("child");
        return dsl.select(CATEGORIES.ID, CATEGORIES.SLUG, CATEGORIES.NAME, CATEGORIES.PARENT_ID, count(LISTINGS.ID))
                .from(CATEGORIES).leftJoin(child).on(child.PARENT_ID.eq(CATEGORIES.ID))
                .leftJoin(LISTINGS).on(LISTINGS.CATEGORY_ID.eq(coalesce(child.ID, CATEGORIES.ID)))
                .and(LISTINGS.STATUS.eq("ACTIVE"))
                .groupBy(CATEGORIES.ID).orderBy(CATEGORIES.ID)
                .fetch(Records.mapping(Category::new));
    }

    public List<Auction> popular(OffsetDateTime now) {
        var bids = count(BIDS.ID);
        return dsl.select(AUCTIONS.LISTING_ID, AUCTIONS.CURRENT_PRICE, AUCTIONS.ENDS_AT, bids)
                .from(AUCTIONS).join(LISTINGS).on(LISTINGS.ID.eq(AUCTIONS.LISTING_ID))
                .leftJoin(BIDS).on(BIDS.LISTING_ID.eq(AUCTIONS.LISTING_ID))
                .where(AUCTIONS.STATUS.eq("OPEN"), AUCTIONS.STARTS_AT.le(now),
                        AUCTIONS.ENDS_AT.gt(now), LISTINGS.STATUS.eq("ACTIVE"))
                .groupBy(AUCTIONS.LISTING_ID)
                .orderBy(bids.desc(), AUCTIONS.ENDS_AT.asc(), AUCTIONS.LISTING_ID.desc())
                .limit(4).fetch(Records.mapping(Auction::new));
    }

    public Personal personal(long user, OffsetDateTime now) {
        var unread = dsl.selectCount().from(MESSAGES)
                .join(CONVERSATIONS).on(CONVERSATIONS.ID.eq(MESSAGES.CONVERSATION_ID))
                .join(LISTINGS).on(LISTINGS.ID.eq(CONVERSATIONS.LISTING_ID))
                .where(MESSAGES.READ_AT.isNull(), MESSAGES.SENDER_ID.ne(user),
                        CONVERSATIONS.BUYER_ID.eq(user).or(LISTINGS.SELLER_ID.eq(user)));
        var participating = dsl.selectCount().from(AUCTIONS)
                .where(AUCTIONS.STATUS.eq("OPEN"), AUCTIONS.ENDS_AT.gt(now),
                        AUCTIONS.LISTING_ID.in(select(BIDS.LISTING_ID).from(BIDS).where(BIDS.BIDDER_ID.eq(user)))
                                .or(AUCTIONS.LISTING_ID.in(select(BID_LIMITS.LISTING_ID).from(BID_LIMITS)
                                        .where(BID_LIMITS.BIDDER_ID.eq(user)))));
        return dsl.select(field(selectCount().from(FAVORITES).where(FAVORITES.USER_ID.eq(user))),
                        field(unread), field(participating)).fetchSingle(Records.mapping(Personal::new));
    }

    public int active(long seller) {
        return dsl.fetchCount(LISTINGS, LISTINGS.SELLER_ID.eq(seller), LISTINGS.STATUS.eq("ACTIVE"));
    }

    public int saved(long seller) {
        return dsl.selectCount().from(FAVORITES).join(LISTINGS).on(LISTINGS.ID.eq(FAVORITES.LISTING_ID))
                .where(LISTINGS.SELLER_ID.eq(seller), FAVORITES.USER_ID.ne(seller), LISTINGS.STATUS.eq("ACTIVE"))
                .fetchSingle().value1();
    }

    public Map<LocalDate, Long> views(long seller, LocalDate first, LocalDate last) {
        var day = LISTING_DAILY_VIEWS.VIEW_DATE;
        var total = sum(LISTING_DAILY_VIEWS.VIEWS).cast(Long.class);
        return dsl.select(day, total).from(LISTING_DAILY_VIEWS)
                .join(LISTINGS).on(LISTINGS.ID.eq(LISTING_DAILY_VIEWS.LISTING_ID))
                .where(LISTINGS.SELLER_ID.eq(seller), day.between(first, last))
                .groupBy(day).fetchMap(day, total);
    }

    public Map<LocalDate, Integer> sales(long seller, OffsetDateTime first, OffsetDateTime now, String zone) {
        var day = field("({0} at time zone {1})::date", LocalDate.class, LISTINGS.SOLD_AT, val(zone));
        var sales = count();
        return dsl.select(day, sales).from(LISTINGS)
                .where(LISTINGS.SELLER_ID.eq(seller), LISTINGS.SOLD_AT.between(first, now))
                .groupBy(inline(1)).fetchMap(day, sales);
    }

    public List<Revenue> revenue(long seller, OffsetDateTime first, OffsetDateTime now) {
        return dsl.select(LISTINGS.CURRENCY, sum(LISTINGS.FINAL_PRICE), count()).from(LISTINGS)
                .where(LISTINGS.SELLER_ID.eq(seller), LISTINGS.SOLD_AT.between(first, now))
                .groupBy(LISTINGS.CURRENCY).orderBy(LISTINGS.CURRENCY)
                .fetch(Records.mapping(Revenue::new));
    }

    public List<Performance> performance(long seller, LocalDate first, LocalDate last, int limit, int offset) {
        // Independent aggregates prevent multiplying views by the number of bids or bookmarks.
        var views = field(select(coalesce(sum(LISTING_DAILY_VIEWS.VIEWS).cast(Long.class), 0L))
                .from(LISTING_DAILY_VIEWS).where(LISTING_DAILY_VIEWS.LISTING_ID.eq(LISTINGS.ID),
                        LISTING_DAILY_VIEWS.VIEW_DATE.between(first, last))).as("visits");
        var favorites = field(selectCount().from(FAVORITES).where(FAVORITES.LISTING_ID.eq(LISTINGS.ID),
                FAVORITES.USER_ID.ne(seller)));
        var conversations = field(selectCount().from(CONVERSATIONS).where(CONVERSATIONS.LISTING_ID.eq(LISTINGS.ID)));
        var bids = field(selectCount().from(BIDS).where(BIDS.LISTING_ID.eq(LISTINGS.ID)));
        return dsl.select(LISTINGS.ID, LISTINGS.TITLE, LISTINGS.STATUS, LISTINGS.LISTING_TYPE,
                        views, favorites, conversations, bids, LISTINGS.FINAL_PRICE, LISTINGS.CURRENCY)
                .from(LISTINGS).where(LISTINGS.SELLER_ID.eq(seller))
                .orderBy(views.desc(), LISTINGS.CREATED_AT.desc(), LISTINGS.ID.desc())
                .limit(limit).offset(offset).fetch(Records.mapping(Performance::new));
    }
}
