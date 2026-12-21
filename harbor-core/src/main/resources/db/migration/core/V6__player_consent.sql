-- Current game consent only (proposed). Account deletion also removes the receipt.
CREATE TABLE player_consent (
    uuid UUID NOT NULL PRIMARY KEY,
    terms_version DATE NOT NULL,
    privacy_version DATE NOT NULL,
    age_confirmed BOOLEAN NOT NULL,
    accepted_at TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CONSTRAINT fk_player_consent_account FOREIGN KEY (uuid) REFERENCES players(uuid) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;
