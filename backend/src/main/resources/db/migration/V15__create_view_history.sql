CREATE TABLE view_history (
    user_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    viewed_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (user_id, listing_id)
);
CREATE INDEX view_history_recent_idx ON view_history (user_id, viewed_at DESC, listing_id DESC);
CREATE INDEX view_history_listing_idx ON view_history (listing_id);
CREATE INDEX listings_active_category_idx ON listings (category_id, created_at DESC, id DESC)
    WHERE status = 'ACTIVE';
