-- Existing fish/gear cannot be assigned a comparable variant from their display names.
ALTER TABLE auction_listing
    ADD COLUMN trade_variant VARCHAR(80) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD INDEX idx_auction_variant (item_id, trade_variant, state, id);
