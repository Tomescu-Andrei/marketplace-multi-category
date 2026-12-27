package com.marketplace.repository;

import com.marketplace.dto.NotificationResponse;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

import static com.marketplace.jooq.Tables.BIDS;
import static com.marketplace.jooq.Tables.LISTINGS;
import static com.marketplace.jooq.Tables.NOTIFICATIONS;

@Repository
public class NotificationRepository {
    private final DSLContext dsl;

    public NotificationRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    public void add(long recipient, long bidId, String eventType) {
        dsl.insertInto(NOTIFICATIONS)
                .set(NOTIFICATIONS.USER_ID, recipient)
                .set(NOTIFICATIONS.BID_ID, bidId)
                .set(NOTIFICATIONS.EVENT_TYPE, eventType)
                .onConflict(NOTIFICATIONS.BID_ID, NOTIFICATIONS.EVENT_TYPE).doNothing().execute();
    }

    public List<NotificationResponse> inbox(long userId, int limit, int offset) {
        return dsl.select(NOTIFICATIONS.ID, NOTIFICATIONS.EVENT_TYPE, BIDS.LISTING_ID, LISTINGS.TITLE,
                        BIDS.AMOUNT, LISTINGS.CURRENCY, NOTIFICATIONS.CREATED_AT, NOTIFICATIONS.READ_AT)
                .from(NOTIFICATIONS)
                .join(BIDS).on(BIDS.ID.eq(NOTIFICATIONS.BID_ID))
                .join(LISTINGS).on(LISTINGS.ID.eq(BIDS.LISTING_ID))
                .where(NOTIFICATIONS.USER_ID.eq(userId))
                .orderBy(NOTIFICATIONS.ID.desc()).limit(limit).offset(offset)
                .fetch(org.jooq.Records.mapping(NotificationResponse::new));
    }

    public int unreadCount(long userId) {
        return dsl.fetchCount(NOTIFICATIONS, NOTIFICATIONS.USER_ID.eq(userId).and(NOTIFICATIONS.READ_AT.isNull()));
    }

    public void markRead(long userId, Long id) {
        var condition = NOTIFICATIONS.USER_ID.eq(userId).and(NOTIFICATIONS.READ_AT.isNull());
        if (id != null) condition = condition.and(NOTIFICATIONS.ID.eq(id));
        dsl.update(NOTIFICATIONS).set(NOTIFICATIONS.READ_AT, OffsetDateTime.now()).where(condition).execute();
    }
}
