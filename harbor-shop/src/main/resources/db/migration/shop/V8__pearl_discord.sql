-- (proposed) Notification checkpoints only. Never edit the financial ledger.
CREATE TABLE pearl_discord_delivery (
    event_key VARCHAR(96) NOT NULL PRIMARY KEY,
    observed VARCHAR(80) NOT NULL,
    sent_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO pearl_discord_delivery(event_key,observed)
SELECT 'ledger-start', COALESCE(MAX(id),0) FROM pearl_ledger;

INSERT INTO pearl_discord_delivery(event_key,observed)
SELECT CONCAT('p:',p.tx_id), CONCAT(p.state,':',IF(p.tx_id LIKE 'web:%',COALESCE(SUBSTRING_INDEX(p.detail,' ',1),''),''),':',COALESCE(m.refund_hold,0))
FROM purchases p LEFT JOIN pearl_payment m ON p.uuid=m.uuid AND p.tx_id=m.payment_ref;
