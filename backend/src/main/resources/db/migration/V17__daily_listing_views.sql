CREATE TABLE listing_daily_views (
    listing_id BIGINT NOT NULL REFERENCES listings(id) ON DELETE CASCADE,
    view_date DATE NOT NULL,
    views INTEGER NOT NULL CHECK (views > 0),
    PRIMARY KEY (listing_id, view_date)
);
CREATE INDEX listings_sales_by_seller_idx ON listings(seller_id, sold_at)
    WHERE sold_at IS NOT NULL;
