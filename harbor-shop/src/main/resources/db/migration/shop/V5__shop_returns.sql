-- (proposed) Existing orders have no first-use history. Only new purchases receive a window.
CREATE TABLE shop_return_window (
    order_id UUID NOT NULL PRIMARY KEY,
    uuid UUID NOT NULL,
    expires_at TIMESTAMP(3) NOT NULL,
    item_count INT NOT NULL,
    used_at TIMESTAMP(3) NULL,
    returned_at TIMESTAMP(3) NULL,
    INDEX idx_return_owner (uuid, returned_at, used_at, expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE shop_return_lot (
    order_id UUID NOT NULL,
    lot_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    PRIMARY KEY(order_id, lot_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE shop_return_settings (
    uuid UUID NOT NULL PRIMARY KEY,
    newest BOOLEAN NOT NULL DEFAULT FALSE,
    alerts BOOLEAN NOT NULL DEFAULT TRUE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
