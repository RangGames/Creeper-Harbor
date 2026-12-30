-- One parent per checkout. Individual lots remain addressable for exact returns and reversals.
CREATE TABLE pearl_payment (
    uuid UUID NOT NULL,
    payment_ref VARCHAR(80) NOT NULL,
    prioritize_after TIMESTAMP(3) NOT NULL,
    spent BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (uuid, payment_ref)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

ALTER TABLE pearl_lot ADD COLUMN payment_ref VARCHAR(80) NULL,
    ADD INDEX idx_lot_payment (uuid, payment_ref);

-- Historical checkout lines use tx_id#1, tx_id#2, ... . Only strip a suffix for
-- confirmed multi-line purchases. Never merge unrelated free/admin references.
UPDATE pearl_lot l
LEFT JOIN purchases p ON p.uuid=l.uuid AND p.tx_id=l.source_ref
LEFT JOIN purchases sibling ON sibling.uuid=p.uuid
 AND sibling.tx_id=CONCAT(REGEXP_REPLACE(p.tx_id,'#[0-9]+$',''),
                          IF(p.tx_id LIKE '%#1','#2','#1'))
SET l.payment_ref=IF(sibling.tx_id IS NOT NULL AND p.tx_id REGEXP '#[0-9]+$',
                     REGEXP_REPLACE(p.tx_id,'#[0-9]+$',''),l.source_ref)
WHERE l.paid=1 AND (p.tx_id IS NOT NULL OR EXISTS (
    SELECT 1 FROM pearl_ledger e WHERE e.uuid=l.uuid AND e.ref_id=l.source_ref
    AND e.reason IN ('TOPUP','SUBSCRIPTION_MONTHLY')));

-- Restored orders can have a full balance despite prior use.
INSERT INTO pearl_payment (uuid,payment_ref,prioritize_after,spent)
SELECT l.uuid,l.payment_ref,TIMESTAMPADD(DAY,7,MAX(l.created_at)),
       MAX(l.remaining<l.amount OR EXISTS (SELECT 1 FROM shop_return_lot r WHERE r.lot_id=l.lot_id))
FROM pearl_lot l WHERE l.payment_ref IS NOT NULL GROUP BY l.uuid,l.payment_ref;

ALTER TABLE pearl_lot ADD CONSTRAINT fk_lot_payment FOREIGN KEY (uuid,payment_ref)
    REFERENCES pearl_payment(uuid,payment_ref);
