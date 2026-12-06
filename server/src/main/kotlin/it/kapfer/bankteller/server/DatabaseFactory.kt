package it.kapfer.bankteller.server

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import it.kapfer.bankteller.database.BankTellerDatabase
import org.slf4j.LoggerFactory

object DatabaseFactory {
    private val logger = LoggerFactory.getLogger(DatabaseFactory::class.java)

    // Test-support visibility into the factory's own connection (the FK
    // pragma contract is per connection — a test's own driver would read its
    // own setting, not the factory's). Holds the driver of the most recent
    // init() call; production code never reads it.
    internal var lastInitializedDriver: JdbcSqliteDriver? = null
        private set

    fun init(): BankTellerDatabase {
        // Resolution order: database.path system property → DATABASE_PATH env
        // → project-relative default. The container deployment sets
        // DATABASE_PATH=/data/bankteller.db explicitly in compose; this
        // default serves only unconfigured local runs, so it must not point
        // at a container-only absolute path (the pre-change /data default
        // crashed bare local runs).
        val dbPath = System.getProperty("database.path")
            ?: System.getenv("DATABASE_PATH")
            ?: "./data/bankteller.db"
        java.nio.file.Files.createDirectories(
            java.nio.file.Paths.get(dbPath).toAbsolutePath().parent,
        )
        // Per-connection pragma configuration. SQLite applies these settings
        // per connection and cannot persist them in the file — and
        // SQLDelight's JdbcSqliteDriver with a FILE-backed URL opens a NEW
        // raw JDBC connection per statement outside transactions
        // (ThreadedConnectionManager: getConnection lazily, closeConnection
        // after each non-transactional statement). A one-shot
        // `PRAGMA foreign_keys=ON` therefore governs only that single
        // ephemeral connection. The JDBC connection properties ride
        // DriverManager.getConnection on EVERY connection sqlite-jdbc opens
        // (SQLiteConfig applies them at connection birth) — the only way to
        // satisfy the per-connection contract (enable-db-foreign-keys,
        // design D3) under this driver.
        //
        // FK enforcement is a HARD prerequisite of the ownership CASCADE
        // clauses in the schema sources (design D5): on a cascade-less
        // database enforcement makes every parent-first deletion path
        // throw. foreign_keys=ON must precede any DML — as a connection
        // property it is set before the first statement runs on each
        // connection.
        val connectionProperties = java.util.Properties().apply {
            // SQLiteConfig-backed pragmas (org.sqlite.SQLiteConfig.Pragma):
            // busy_timeout (ms) and foreign_keys enforcement.
            setProperty("busy_timeout", "5000")
            setProperty("foreign_keys", "true")
        }
        val driver = JdbcSqliteDriver("jdbc:sqlite:$dbPath", connectionProperties)
        // journal_mode=WAL persists in the file (unlike the per-connection
        // settings above), so the plain pragma form remains correct here.
        driver.execute(null, "PRAGMA journal_mode=WAL", 0)
        lastInitializedDriver = driver

        // Versioned migration. A fresh database (user_version = 0) gets the full
        // schema via create(); an existing database (user_version = 1, from
        // before eb_sessions/accounts existed) is upgraded via the numbered
        // .sqm migrations (2.sqm adds eb_sessions + accounts). The migrations
        // use CREATE TABLE IF NOT EXISTS, so re-running them on a database
        // that already has some or all of their tables is safe — a partially
        // applied interim schema just has less to do.
        //
        // Loud-failure paths (a broken database must never fail DEFERRED with a
        // raw SQLite error inside some later transaction):
        //   1. user_version = 0 with some tables present → the ladder below
        //      resolves the effective version and the pending migration
        //      re-runs; CREATE TABLE IF NOT EXISTS is safe, while a duplicate
        //      ALTER TABLE ADD COLUMN (migration 4/5 on a DB holding only part
        //      of its columns) fails loudly on the duplicate column (accepted
        //      pre-release ruling).
        //   2. user_version = 0 with a full schema → the ladder's top rung
        //      (all migration-4 through migration-8 artifacts present) resolves
        //      to latest and no migration runs; anything less resolves to a
        //      prior version.
        //   3. user_version == Schema.version (the DB claims to be current) but
        //      missing schema objects → the ladder never runs
        //      (user_version != 0) and no migration can repair it (nothing is
        //      pending) — the boot-time sanity check below exits loudly with
        //      the recreate instruction instead of a deferred "no such
        //      column/table" inside the first sync or merge.
        var currentVersion = driver.executeQuery<Long>(
            identifier = null,
            sql = "PRAGMA user_version",
            mapper = { cursor -> if (cursor.next().value) app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0) ?: 0L) else app.cash.sqldelight.db.QueryResult.Value(0L) },
            parameters = 0,
        ).value

        // Column-presence check via the pragma table-valued function. The
        // table name is interpolated from a fixed internal literal (never
        // user input); the column name is bound. Used by the version-inference
        // ladder AND by the boot-time sanity check below.
        fun columnExists(table: String, column: String) = driver.executeQuery<Boolean>(
            identifier = null,
            sql = "SELECT COUNT(*) > 0 FROM pragma_table_info('$table') WHERE name = ?",
            mapper = { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.next().value && (cursor.getLong(0) ?: 0L) > 0L) },
            parameters = 1,
            binders = { bindString(0, column) },
        ).value

        // Table-presence check (sqlite_master). Used by the ladder and the
        // boot-time sanity check; migration 5 added the sync_outcomes table,
        // which — unlike earlier migrations — is NOT distinguishable by a
        // column on an existing table.
        fun tableExists(name: String) = driver.executeQuery<Boolean>(
            identifier = null,
            sql = "SELECT COUNT(*) > 0 FROM sqlite_master WHERE type = 'table' AND name = ?",
            mapper = { cursor -> app.cash.sqldelight.db.QueryResult.Value(cursor.next().value && (cursor.getLong(0) ?: 0L) > 0L) },
            parameters = 1,
            binders = { bindString(0, name) },
        ).value

        if (currentVersion == 0L) {
            // user_version = 0 predates version tracking entirely, so the
            // effective version has to be inferred from the tables that exist:
            //   1. The FULL current schema is already present — e.g. an older
            //      image used a swallow-on-failure Schema.create() that created
            //      eb_sessions + accounts, then failed on the pre-existing
            //      system_config and was swallowed, every time without ever
            //      writing user_version. This is the exact state a production
            //      DB is in after running an interim image: re-running the
            //      migrate() would fail with "table eb_sessions already exists".
            //   2. Only system_config exists — a true legacy database created
            //      before eb_sessions/accounts (when 1.sqm was the latest
            //      migration, i.e. effective version Schema.version - 1).
            //   3. Nothing exists — genuinely fresh, create() from scratch.
            //
            // Since migration 4 (bic + in_consent + identification_hash
            // columns), migration 5 (sync_outcomes table + rate_limit_skip
            // column), migration 6 (sessions/flow_records/eb_application
            // tables) and migration 7 (transactions table + sync_outcomes.kind
            // discriminator + accounts.transaction_watermark column) and
            // migration 8 (transactions identity / pending-overlay columns) the
            // FULL schema can no longer be distinguished by table presence
            // alone — and since task 2.6 the migration-7 transactions table is
            // BORN with the record-everything capture columns (design D9,
            // amended in place), so the top rung requires those columns too.
            //
            // a database carrying all the legacy tables may still be at a
            // PRIOR version. The ladder therefore ALSO checks the
            // migration-added columns/table: only a database with ALL of them
            // present resolves to the latest version; every prior state
            // resolves to its version so the pending migration applies (never
            // "assume latest"). No intermediate rung exists: a database
            // holding only part of a migration's artifacts (e.g. bic +
            // in_consent without the hash — the previous draft of migration 4,
            // or rate_limit_skip without the sync_outcomes table) resolves to
            // the prior version and re-runs that migration, which fails loudly
            // on the duplicate ALTER — accepted pre-release ruling (no shipped
            // database exists at such a state; dev databases are recreated).
            // A database STAMPED at Schema.version in that same intermediate
            // state bypasses this ladder entirely (user_version != 0) — that
            // case is the boot-time sanity check's loud path (3) below.
            // SQLDelight versioning: file N.sqm migrates version N -> N+1 and
            // Schema.version = (number of .sqm files) + 1.
            val hasEbSessions = tableExists("eb_sessions")
            val hasAccounts = tableExists("accounts")
            val hasBalances = tableExists("balances")
            val hasSyncLog = tableExists("sync_log")
            val hasSystemConfig = tableExists("system_config")
            val hasSyncOutcomes = tableExists("sync_outcomes")
            val hasBic = columnExists("eb_sessions", "bic")
            val hasInConsent = columnExists("accounts", "in_consent")
            val hasIdentificationHash = columnExists("accounts", "identification_hash")
            val hasRateLimitSkip = columnExists("eb_sessions", "rate_limit_skip")
            // Migration 6 (server-side-session-storage) adds three tables and
            // nothing else — table presence alone distinguishes it.
            val hasSessions = tableExists("sessions")
            val hasFlowRecords = tableExists("flow_records")
            val hasEbApplication = tableExists("eb_application")
            // Migration 7 (transaction-sync) adds the transactions table, the
            // sync_outcomes.kind discriminator and the
            // accounts.transaction_watermark column. The table is born WITH its
            // record-everything capture columns (design D9, task 2.6 — amended
            // into 7.sqm in place while the change is un-archived and the schema
            // pre-production). Both rungs that require the table therefore
            // require the capture columns too: a database carrying the table
            // but MISSING any capture column is the intermediate, un-amended
            // pre-release state, resolves to the PRIOR version, and re-runs
            // migration 7 wholesale — failing loudly on the already-applied
            // ALTERs (accepted pre-release ruling, same as every partial
            // migration state: no shipped database exists at such a state; dev
            // databases are recreated, never silently migrated). columnExists
            // on a missing table is false, so a database without the table is
            // caught by the same checks.
            val hasTransactions = tableExists("transactions")
            val hasOutcomeKind = columnExists("sync_outcomes", "kind")
            val hasTransactionWatermark = columnExists("accounts", "transaction_watermark")
            val hasMerchantCategoryCode = columnExists("transactions", "merchant_category_code")
            val hasReferenceNumber = columnExists("transactions", "reference_number")
            val hasReferenceNumberSchema = columnExists("transactions", "reference_number_schema")
            val hasExchangeRate = columnExists("transactions", "exchange_rate")
            val hasTransactionNote = columnExists("transactions", "note")
            val hasCreditorOtherIdentification = columnExists("transactions", "creditor_other_identification")
            val hasCreditorOtherScheme = columnExists("transactions", "creditor_other_scheme")
            val hasDebtorOtherIdentification = columnExists("transactions", "debtor_other_identification")
            val hasDebtorOtherScheme = columnExists("transactions", "debtor_other_scheme")
            val hasCaptureColumns = hasMerchantCategoryCode && hasReferenceNumber &&
                hasReferenceNumberSchema && hasExchangeRate && hasTransactionNote &&
                hasCreditorOtherIdentification && hasCreditorOtherScheme &&
                hasDebtorOtherIdentification && hasDebtorOtherScheme
            // Migration 8 (transaction-sync tasks 2.2/2.3) adds the booked
            // identity and pending-overlay/promotion columns to transactions.
            // The top rung requires ALL FOUR, so a v8 database (migration 7
            // applied, migration 8 not) resolves to the prior version and
            // migration 8 applies. columnExists on a missing table is false.
            val hasContentHash = columnExists("transactions", "content_hash")
            val hasPendingAbsenceStreak = columnExists("transactions", "pending_absence_streak")
            val hasPromotedFromStatus = columnExists("transactions", "promoted_from_status")
            val hasPromotedPreviousAmount = columnExists("transactions", "promoted_previous_amount")
            val hasMigration8Columns = hasContentHash && hasPendingAbsenceStreak &&
                hasPromotedFromStatus && hasPromotedPreviousAmount
            currentVersion = when {
                // Full current schema INCLUDING migration 8's four identity /
                // pending-overlay columns and migration 7's capture columns
                // (the amended-in-place transactions DDL) → latest.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog &&
                    hasBic && hasInConsent && hasIdentificationHash &&
                    hasSyncOutcomes && hasRateLimitSkip &&
                    hasSessions && hasFlowRecords && hasEbApplication &&
                    hasTransactions && hasOutcomeKind && hasTransactionWatermark &&
                    hasCaptureColumns && hasMigration8Columns ->
                    BankTellerDatabase.Schema.version
                // Migration-7 artifacts present (including the capture
                // columns), migration 8's columns absent: the database
                // predates migration 8 — infer the PRIOR version so migration
                // 8 applies.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog &&
                    hasBic && hasInConsent && hasIdentificationHash &&
                    hasSyncOutcomes && hasRateLimitSkip &&
                    hasSessions && hasFlowRecords && hasEbApplication &&
                    hasTransactions && hasOutcomeKind && hasTransactionWatermark &&
                    hasCaptureColumns ->
                    BankTellerDatabase.Schema.version - 1
                // Migration-6 artifacts present, migration 7's artifacts
                // absent (the transactions table / its capture columns,
                // sync_outcomes.kind, or the watermark — a partial migration-7
                // state is treated as prior here, never as latest, so the
                // amended migration re-runs wholesale and fails loudly on the
                // already-applied ALTERs): infer the PRIOR version so migration
                // 7 applies.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog &&
                    hasBic && hasInConsent && hasIdentificationHash &&
                    hasSyncOutcomes && hasRateLimitSkip &&
                    hasSessions && hasFlowRecords && hasEbApplication ->
                    BankTellerDatabase.Schema.version - 2
                // Migration-5 artifacts present, migration 6's tables absent:
                // the database predates migration 6 — infer the PRIOR version
                // so migration 6 applies.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog &&
                    hasBic && hasInConsent && hasIdentificationHash &&
                    hasSyncOutcomes && hasRateLimitSkip ->
                    BankTellerDatabase.Schema.version - 3
                // All four tables + the migration-4 columns, but WITHOUT the
                // migration-5 artifacts: the database predates migration 5 —
                // infer the PRIOR version so migration 5 applies.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog &&
                    hasBic && hasInConsent && hasIdentificationHash ->
                    BankTellerDatabase.Schema.version - 4
                // All four tables but WITHOUT the migration-4 columns: the
                // database predates migration 4 — infer the PRIOR version so
                // migration 4 (the ALTERs) applies.
                hasEbSessions && hasAccounts && hasBalances && hasSyncLog ->
                    BankTellerDatabase.Schema.version - 5
                // eb_sessions + accounts but no balances/sync_log: the database
                // predates migration 3 — infer the PRIOR version so the pending
                // migration applies (not "assume latest").
                hasEbSessions && hasAccounts -> BankTellerDatabase.Schema.version - 6
                hasSystemConfig -> BankTellerDatabase.Schema.version - 7
                else -> 0
            }
        }
        if (currentVersion == 0L) {
            BankTellerDatabase.Schema.create(driver)
        } else if (currentVersion < BankTellerDatabase.Schema.version) {
            BankTellerDatabase.Schema.migrate(driver, currentVersion, BankTellerDatabase.Schema.version)
        }

        // Boot-time schema sanity check (loud path 3): a database stamped at
        // Schema.version claims to be current. If it is missing any of the
        // current schema's distinguishing objects — migration-4 columns,
        // migration 5's sync_outcomes table or rate_limit_skip column,
        // migration 6's sessions/flow_records/eb_application tables, migration
        // 7's transactions table / capture columns / sync_outcomes.kind /
        // account watermark, migration 8's transactions identity /
        // pending-overlay columns — it
        // is an intermediate pre-release state (e.g. the previous draft of
        // migration 4/5/6/7/8) — the version-inference ladder only runs for
        // user_version = 0, so no migration will ever repair it, and without
        // this check it would fail DEFERRED with a raw SQLite "no such
        // column/table" inside the first sync or merge. Exit loudly and point
        // at the recreate instruction.
        if (currentVersion == BankTellerDatabase.Schema.version) {
            val missingObjects = listOfNotNull(
                "eb_sessions.bic".takeUnless { columnExists("eb_sessions", "bic") },
                "accounts.in_consent".takeUnless { columnExists("accounts", "in_consent") },
                "accounts.identification_hash".takeUnless { columnExists("accounts", "identification_hash") },
                "eb_sessions.rate_limit_skip".takeUnless { columnExists("eb_sessions", "rate_limit_skip") },
                "sync_outcomes".takeUnless { tableExists("sync_outcomes") },
                "sessions".takeUnless { tableExists("sessions") },
                "flow_records".takeUnless { tableExists("flow_records") },
                "eb_application".takeUnless { tableExists("eb_application") },
                "transactions".takeUnless { tableExists("transactions") },
                "sync_outcomes.kind".takeUnless { columnExists("sync_outcomes", "kind") },
                "accounts.transaction_watermark".takeUnless { columnExists("accounts", "transaction_watermark") },
                "transactions.content_hash".takeUnless { columnExists("transactions", "content_hash") },
                "transactions.pending_absence_streak".takeUnless { columnExists("transactions", "pending_absence_streak") },
                "transactions.promoted_from_status".takeUnless { columnExists("transactions", "promoted_from_status") },
                "transactions.promoted_previous_amount".takeUnless { columnExists("transactions", "promoted_previous_amount") },
                "transactions.merchant_category_code".takeUnless { columnExists("transactions", "merchant_category_code") },
                "transactions.reference_number".takeUnless { columnExists("transactions", "reference_number") },
                "transactions.reference_number_schema".takeUnless { columnExists("transactions", "reference_number_schema") },
                "transactions.exchange_rate".takeUnless { columnExists("transactions", "exchange_rate") },
                "transactions.note".takeUnless { columnExists("transactions", "note") },
                "transactions.creditor_other_identification".takeUnless { columnExists("transactions", "creditor_other_identification") },
                "transactions.creditor_other_scheme".takeUnless { columnExists("transactions", "creditor_other_scheme") },
                "transactions.debtor_other_identification".takeUnless { columnExists("transactions", "debtor_other_identification") },
                "transactions.debtor_other_scheme".takeUnless { columnExists("transactions", "debtor_other_scheme") },
            )
            if (missingObjects.isNotEmpty()) {
                throw IllegalStateException(
                    "Database at $dbPath claims schema version ${BankTellerDatabase.Schema.version} " +
                        "(user_version == Schema.version) but is missing schema object(s): ${missingObjects.joinToString(", ")}. " +
                        "This is the pre-release intermediate draft state — the version-inference ladder only runs for " +
                        "user_version = 0, so no migration can repair it. Delete the pre-release dev database file " +
                        "($dbPath) and let the server recreate it from scratch; it is a disposable dev artifact."
                )
            }
        }

        // Log-only boot-time constraint check (enable-db-foreign-keys, design
        // D4): deliberately a DIFFERENT severity from the sanity check above —
        // orphans do not prevent the database from working (enforcement gates
        // future writes, not reads of pre-existing rows), so this never
        // blocks or fails startup. One console line per violating table,
        // with the violation count and mitigation guidance. Runs after
        // migration and after enforcement is on; placement before the
        // user_version stamp does not affect behavior (it never mutates).
        run {
            // The pragma's table-valued function: one row per violating
            // child row (table, rowid, parent, fkid). Group by table for the
            // one-line-per-table log.
            val violationCounts = mutableMapOf<String, Long>()
            driver.executeQuery<Long>(
                identifier = null,
                sql = "SELECT \"table\", COUNT(*) FROM pragma_foreign_key_check GROUP BY \"table\"",
                mapper = { cursor ->
                    if (cursor.next().value) {
                        // Column 0 is the violating table, column 1 the count.
                        val table = cursor.getString(0) ?: "unknown"
                        val count = cursor.getLong(1) ?: 0L
                        violationCounts[table] = count
                    }
                    app.cash.sqldelight.db.QueryResult.Value(0L)
                },
                parameters = 0,
            )
            for ((table, count) in violationCounts) {
                logger.warn(
                    "Database at $dbPath: table '$table' contains $count row(s) violating foreign-key constraints " +
                        "(stale, harmless — they gate nothing; delete them to clean up). Startup continues.",
                )
            }
        }

        // SQLDelight's generated Schema.create/migrate do NOT track PRAGMA
        // user_version themselves — the caller must. Without this, a second
        // init() on the same file (e.g. a test seeding the DB and then booting
        // the module, or a production restart) would re-run create() and fail
        // with "table already exists".
        driver.execute(null, "PRAGMA user_version = ${BankTellerDatabase.Schema.version}", 0)

        return BankTellerDatabase(driver)
    }
}
