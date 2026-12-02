-- Phase 8.0: Account concurrency protection.
--
-- accounts.balance is a running total maintained by the transaction service. Add an
-- optimistic-locking version so two concurrent writers that read the same balance
-- cannot silently overwrite each other. Existing accounts start at version 0 and keep
-- their current balances unchanged. V1-V7 are never edited.
ALTER TABLE accounts
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
