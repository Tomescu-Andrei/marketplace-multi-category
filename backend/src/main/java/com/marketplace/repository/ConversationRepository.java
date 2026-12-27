package com.marketplace.repository;

import com.marketplace.dto.Trading.*;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static com.marketplace.jooq.Tables.*;
import static org.jooq.impl.DSL.*;

@Repository
public class ConversationRepository {
    private final DSLContext dsl;

    public ConversationRepository(DSLContext dsl) { this.dsl = dsl; }

    public Optional<Seller> seller(long id) {
        var sales = field(selectCount().from(LISTINGS)
                .where(LISTINGS.SELLER_ID.eq(id), LISTINGS.STATUS.eq("SOLD")));
        return dsl.select(USERS.ID, USERS.USERNAME, USERS.DISPLAY_NAME, USERS.CREATED_AT, sales)
                .from(USERS).where(USERS.ID.eq(id)).fetchOptional(org.jooq.Records.mapping(Seller::new));
    }

    public long open(long listingId, long buyer) {
        return dsl.insertInto(CONVERSATIONS).set(CONVERSATIONS.LISTING_ID, listingId)
                .set(CONVERSATIONS.BUYER_ID, buyer)
                .onConflict(CONVERSATIONS.LISTING_ID, CONVERSATIONS.BUYER_ID).doUpdate()
                .set(CONVERSATIONS.BUYER_ID, buyer).returning().fetchSingle().getId();
    }

    private Condition member(long user) {
        return CONVERSATIONS.BUYER_ID.eq(user).or(LISTINGS.SELLER_ID.eq(user));
    }

    public boolean lock(long id, long user) {
        return dsl.select(CONVERSATIONS.ID).from(CONVERSATIONS)
                .join(LISTINGS).on(LISTINGS.ID.eq(CONVERSATIONS.LISTING_ID))
                .where(CONVERSATIONS.ID.eq(id), member(user))
                .forUpdate().of(CONVERSATIONS).fetchOptional().isPresent();
    }

    public List<ThreadInfo> threads(long user, Long id, int offset) {
        var latest = field(select(max(MESSAGES.ID)).from(MESSAGES)
                .where(MESSAGES.CONVERSATION_ID.eq(CONVERSATIONS.ID)));
        var last = MESSAGES.as("last_message");
        var unread = field(selectCount().from(MESSAGES).where(MESSAGES.CONVERSATION_ID.eq(CONVERSATIONS.ID),
                MESSAGES.SENDER_ID.ne(user), MESSAGES.READ_AT.isNull()));
        var other = when(CONVERSATIONS.BUYER_ID.eq(user), LISTINGS.SELLER_ID).otherwise(CONVERSATIONS.BUYER_ID);
        return dsl.select(CONVERSATIONS.ID, LISTINGS.ID, LISTINGS.TITLE, USERS.USERNAME,
                        left(last.BODY, 100), last.SENT_AT, unread)
                .from(CONVERSATIONS).join(LISTINGS).on(LISTINGS.ID.eq(CONVERSATIONS.LISTING_ID))
                .join(USERS).on(USERS.ID.eq(other)).join(last).on(last.ID.eq(latest))
                .where(member(user), id == null ? noCondition() : CONVERSATIONS.ID.eq(id))
                .orderBy(last.ID.desc()).limit(21).offset(offset)
                .fetch(org.jooq.Records.mapping(ThreadInfo::new));
    }

    public Message send(long id, long user, String text) {
        return dsl.insertInto(MESSAGES).set(MESSAGES.CONVERSATION_ID, id)
                .set(MESSAGES.SENDER_ID, user).set(MESSAGES.BODY, text)
                .returning().fetchSingle(row -> new Message(row.getId(), id, user, text, row.getSentAt()));
    }

    public List<Message> page(long id, Long before) {
        return dsl.select(MESSAGES.ID, MESSAGES.CONVERSATION_ID, MESSAGES.SENDER_ID, MESSAGES.BODY, MESSAGES.SENT_AT)
                .from(MESSAGES).where(MESSAGES.CONVERSATION_ID.eq(id), before == null ? noCondition() : MESSAGES.ID.lt(before))
                .orderBy(MESSAGES.ID.desc()).limit(50).fetch(org.jooq.Records.mapping(Message::new));
    }

    public void read(long id, long user, long through) {
        dsl.update(MESSAGES).set(MESSAGES.READ_AT, OffsetDateTime.now())
                .where(MESSAGES.CONVERSATION_ID.eq(id), MESSAGES.ID.le(through),
                        MESSAGES.SENDER_ID.ne(user), MESSAGES.READ_AT.isNull()).execute();
    }
}
