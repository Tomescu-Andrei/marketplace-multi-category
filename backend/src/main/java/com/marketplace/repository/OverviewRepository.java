package com.marketplace.repository;

import com.marketplace.dto.Overview.*;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

import static com.marketplace.jooq.Tables.*;
import static org.jooq.impl.DSL.*;

@Repository
public class OverviewRepository {
    private final DSLContext dsl;

    public OverviewRepository(DSLContext dsl) { this.dsl = dsl; }

    public List<Category> categories() {
        return dsl.select(CATEGORIES.ID, CATEGORIES.SLUG, CATEGORIES.NAME, count(LISTINGS.ID))
                .from(CATEGORIES).leftJoin(LISTINGS)
                .on(LISTINGS.CATEGORY_ID.eq(CATEGORIES.ID).and(LISTINGS.STATUS.eq("ACTIVE")))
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
}
