# database Delta

## ADDED Requirements

### Requirement: Transactions tables

The schema SHALL add, in one migration, a `transactions` table storing every synced transaction with: the account row reference, the entry's status (`BOOK` | `PDNG` | `CNCL` | `HOLD` | `OTHR` | `RJCT` | `SCHD`), the amount (signed) and currency, the `credit_debit_indicator`, nullable `entry_reference`, nullable `booking_date`/`value_date`/`transaction_date`, nullable creditor/debtor name, nullable creditor/debtor account IBAN, the full `remittance_information` (array of strings, order-preserving), nullable `balance_after_transaction` (amount + currency), nullable `bank_transaction_code`, nullable `merchant_category_code` (ISO 18245), nullable `reference_number` and `reference_number_schema` (the structured payment reference), nullable `exchange_rate`, nullable `note` (free text), nullable creditor/debtor `other` account identification and scheme name (the non-IBAN account identifier — a transaction whose counterparty account has no IBAN but carries an `other` identification stores that identifier, so future automation counterparty rules work even when the IBAN cannot identify the account), the sync-run reference (the `sync_log` row that first recorded the entry), and timestamps for creation and last update. The table SHALL store pending (`PDNG`) and booked (`BOOK`) rows in the same table with the status column as the discriminator (a provisional overlay on the same storage, not a second table) — a pending row's mutable fields SHALL be updated in place across syncs, and its promotion to booked replaces the pending row (same storage, identity handled per the transaction identity requirement below).

The `DatabaseFactory` version-inference ladder (`user_version` path) SHALL extend the established pattern: the top rung requires the new table WITH ALL its capture columns (a database missing the table or any of the record-everything capture columns — `merchant_category_code`, `reference_number`, `reference_number_schema`, `exchange_rate`, `note`, the `other` identification columns — resolves to the prior version and the amended migration applies wholesale, mirroring the established precedent's wording); prior states migrate, never "assume latest"; the inference SHALL be covered by a JVM test exercising the partial paths.

The schema SHALL extend the per-account sync outcomes storage to hold a run's transaction fetch outcome independently of the balance outcome for the same account and run: the outcome storage gains a fetch-kind discriminator (`balance` | `transaction`), so each account-run pair carries up to two outcome rows (one per kind, each with status, error bin, error code, message, and fetch timestamp — the existing vocabulary unchanged). A transaction fetch outcome SHALL NOT overwrite the balance outcome of the same account-run; existing single-kind rows migrate as `balance`-kind. The same migration SHALL add a per-account transaction watermark (`booking_date`-based, nullable — null means the account's next transaction fetch uses the default lookback window, see the `balance-sync` capability's transaction-fetching requirement) and store the sync-run reference on the `transactions` table as a nullable FK with `ON DELETE SET NULL` semantics: the merge's deletion of the previous session's `sync_log` rows nulls the surviving transactions' references (audit trail of the first-recording run is historical metadata, not ownership — the account edge is the ownership edge; the merge's re-pointed matched accounts keep their transaction rows and their references null out cleanly instead of failing or cascading).

#### Scenario: Migration applies to an existing database

- **WHEN** the application starts against a database at the previous schema version
- **THEN** the migration applies and the transactions table, outcome-kind extension, and watermark column exist, without data loss in existing tables

#### Scenario: Independent balance and transaction outcomes

- **WHEN** an account's balance fetch succeeds and its transaction fetch fails in the same run
- **THEN** the account-run pair carries two outcome rows (one `balance`-kind `success`, one `transaction`-kind with the failure's bin), and neither overwrites the other

#### Scenario: Merge nulls the sync-run reference, keeps the rows

- **WHEN** a same-bank re-authorization deletes the previous session's `sync_log` rows while matched accounts keep their transactions
- **THEN** the surviving transaction rows' sync-run references null out and the rows remain (no cascade delete, no constraint failure)

### Requirement: Transaction identity and deduplication

Booked transactions SHALL be identified for upsert purposes by the compound key (account's `identification_hash`, `entry_reference`) per Enable Banking's documentation (unique and immutable for accounts with the same identification hashes, not globally unique). Because Enable Banking documents that some ASPSPs provide no `entry_reference` and some provide duplicates, the identity SHALL have a documented fallback for NULL and duplicate references (the concrete scheme — hash-of-content families with window scoping — is specified in this change's design.md; the spec-level contract is that a re-fetched booked transaction SHALL NOT create a duplicate row when its reference is stable, and NULL-reference transactions SHALL be stored without inventing a fake reference). `transaction_id` SHALL NOT be used as identity (documented by Enable Banking as unstable across fetches).

Pending (`PDNG`) rows SHALL be treated as unkeyed for cross-fetch identity: a pending row's persistence is per-account-per-fetch reconciliation, not entry_reference matching — Enable Banking documents that pending entries may carry no reference at all and that their properties may change or the entry may be cancelled. A booked row arriving for the same underlying movement SHALL replace the account's matching pending row (per the promotion contract in the `transaction-history` capability), and a pending row SHALL be removed only under the removal rule of the `transaction-history` capability's pending-transaction-overlay requirement (booked arrival, or absence across two consecutive sync runs — never a single missed fetch; a transient API gap must not delete a row a later fetch still returns). Pending rows SHALL NOT be counted as transaction history in any total or list count until booked.

#### Scenario: A stable-reference booked transaction re-fetched

- **WHEN** a booked transaction with a stable `entry_reference` is fetched again in a later run
- **THEN** its row is updated in place (no duplicate row is created)

#### Scenario: NULL-entry_reference transaction stored

- **WHEN** a booked transaction without `entry_reference` is fetched
- **THEN** it is stored once under the fallback identity, and a later fetch of the same entry does not duplicate it

#### Scenario: Pending row promoted to booked

- **WHEN** a booked row arrives whose account previously held a pending row for the same underlying movement
- **THEN** the pending row is replaced by the booked row and the promotion is recorded as a state change on the row

### Requirement: Transactions join the connection cleanup transactions

The remove-connection cleanup transaction (per the existing remove-connection requirement's "everything derived from this connection" contract) SHALL delete the connection's `transactions` rows in the same single transaction as the session, accounts, balances, and sync-log deletions. The local-copy deletion transaction SHALL likewise delete the deleted local-copy account's `transactions` rows in the same transaction as its account and balances. The same-bank re-authorization merge SHALL re-point matched accounts' `transactions` rows (data continuity is row-identity continuity — matched accounts keep their transaction history), and the deletion of the previous session's `sync_log` rows SHALL NOT delete matched accounts' transactions.

#### Scenario: Removing a connection deletes its transactions

- **WHEN** a user removes a bank connection
- **THEN** the connection's transactions are deleted in the same transaction as the session, accounts, balances, and sync-log rows — no orphaned transaction rows survive

#### Scenario: Re-authorization preserves matched accounts' transactions

- **WHEN** a same-bank re-authorization matches a previous session's account by identification hash or IBAN
- **THEN** the matched account's transaction rows survive the merge and remain joined to the account row
