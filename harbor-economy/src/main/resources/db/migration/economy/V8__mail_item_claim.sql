-- Proposed: identify the exact delivery being saved, including retries after disconnects.
ALTER TABLE mailbox ADD COLUMN claim_token UUID NULL;
