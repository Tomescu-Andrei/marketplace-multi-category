ALTER TABLE users ADD COLUMN ai_admin boolean NOT NULL DEFAULT false;
ALTER TABLE local_forecasts ADD COLUMN inference_us bigint CHECK (inference_us >= 0);

CREATE INDEX active_asking_prices_idx ON listings(category_id, currency, updated_at DESC, id DESC)
    WHERE status = 'ACTIVE' AND listing_type = 'FIXED_PRICE';
