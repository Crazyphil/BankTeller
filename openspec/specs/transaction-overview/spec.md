# transaction-overview Specification

## Purpose

The Transactions tab's user-facing surfaces: the screen shell and filter deck, the today-anchored timeline with its upcoming horizon, the ledger list item, the running-balance projection, scroll affordances, and the state matrix that keeps every data state honest.

## Requirements

### Requirement: Transactions screen shell and tab integration

The SPA SHALL add a Transactions screen as a top-level tab destination (per the `app-navigation` capability's "Transactions tab entry" requirement), rendered inside `ScreenShell` with `BrandedTopBar` unchanged. The screen SHALL compose: a header zone (title "Transactions", a metadata line — total matching count and the global sync freshness, styled per the dashboard's metadata strip conventions), a pinned filter deck, and an independently scrollable transaction list in `CropSignaledScroll` with the `LedgerScrollbar` (crop hairlines at the deck boundary above and the tab bar boundary below). The screen reads its data from `GET /api/transactions` (per the `transaction-history` capability) and SHALL NOT call Enable Banking from the frontend.

#### Scenario: Screen composition

- **WHEN** the user opens the Transactions tab
- **THEN** the header, pinned filter deck, and scrollable list render inside the shell with the bottom tab bar indicating the Transactions selection

### Requirement: Pinned filter deck

The filter deck SHALL pin above the list and provide, now: a full-text search field (a DENSE 36dp input matching the facet chips' tier, never the default-height stock input — a shared, reusable dense-input component in `ui/components`, not a hand-rolled per-site widget; leading `Search` icon, trailing clear affordance), an account picker, a date-range control, and a status filter (`All` | `Booked` | `Pending`, with a leading icon matching its siblings), plus an active-filter pill strip with a "Clear all" Inline Text XS control. The account picker SHALL group accounts under their bank (deterministic bank and account ordering per the bank-connection-management ordering contract; group headers match the account rows' typography in bold — a group header inside a control is never more prominent than the control's own titles) with a leading compact filter textbox ("Filter accounts…") narrowing the list client-side — with NO redundant title (the highlighted pill and the dropdown's position carry the context) — and SHALL include a "Local copies" group for kept-as-local-copy accounts — **unchecked by default** (per the `transaction-history` capability's local-copy transaction freeze requirement; there is deliberately NO separate "include local copies" toggle: the picker's group check is the single mechanism, individual checks work everywhere). The date-range control SHALL offer the open-ended presets AND a custom range via **Material 3's `DateRangePicker` in a `DatePickerDialog`** (user ruling: a real calendar dialog, not ISO text fields crammed into the compact layout — the picker is locale-native end to end: month names, weekday labels, first-day-of-week, and the input-mode pattern follow the browser locale, and its built-in title/labels localize too, the app's first localized UI copy, accepted as the component's coherent native behavior; the known upstream cosmetic month-label bug CMP-10038 — west-of-UTC misrendering — is accepted as latent, not built around). **Reopening the custom range restores the current range for editing** (user ruling, post-implementation): when the active filter is already a custom range, selecting "Custom range…" opens the dialog with the stored range pre-selected on the calendar (the picker state's initial start/end dates seeded from the stored from/to — the user edits from where they left off, never from an empty selector); opening it with no custom range active (from "All time" or a preset) starts empty.

**Visible-text search rule** (user ruling, the general contract): any text visible on a rendered row SHALL be findable by the search — the search matches the SAME fallback chain the UI renders for the headline (counterparty name → IBAN → first payment-reference line → the literal synthetic "Transaction"), the payment-reference excerpt, the row's account name (visible in the subline), the counterparty IBAN, and the amount via normalized numeric compare (invisible criteria are additive extras on top of visible text, never a substitute: a search for "Transaction" must find rows whose displayed headline is the synthetic fallback). Future filters (tags, automation references) SHALL slot into the deck's facet row without restructuring it. On mobile (<480dp) the facet chips wrap into a horizontally scrollable row and filter selection opens a bottom sheet with 48dp touch targets.

**Empty account selection is honored literally** (user ruling, post-implementation): the account picker permits unchecking every account, and a zero-account selection is a VALID FILTER MATCHING NO ROWS — it is never a fallback to "all accounts" (a pill reading "0 accounts" above an unfiltered list is a contradiction: the pill and the list must tell the same story). The stream returns no rows and the no-filter-results presentation renders (per the state matrix, with copy echoing "No accounts selected") with its "Reset filters" affordance — the way out of the empty state is always explicit reset, never a silent server-side reinterpretation. The same rule binds the API: an explicitly empty account filter selects nothing, distinct from the parameter's absence (all accounts).

**The stored selection prunes to existing accounts** (user ruling, post-implementation): the stored account filter SHALL reference only accounts that exist — stale ids (accounts deleted through connection removal or local-copy deletion) are pruned from the selection whenever the account set is known (accounts payload load/refresh). Pruning is to the SURVIVING subset, never a full filter reset (a 3-account selection losing one account becomes a 2-account selection — the user's selection intent survives partial loss; a reset would discard it silently). Total loss prunes to an explicitly empty selection, which flows into the empty-selection contract above (the "No accounts selected" presentation with its reset affordance) — the pill, the picker, and the list always agree: no ghost ids, no "N accounts" pill over an unchecked picker.

#### Scenario: Account picker with Local copies group

- **WHEN** the user opens the account picker
- **THEN** accounts are grouped by bank with a trailing "Local copies" group whose entries are unchecked; checking the group's header selects all its accounts, and the transactions list includes those accounts' frozen rows

#### Scenario: Empty account selection is a valid empty filter

- **WHEN** the user unchecks every account in the picker (the pill reads "0 accounts")
- **THEN** the stream returns no rows and the no-filter-results presentation renders with copy echoing "No accounts selected" and its "Reset filters" affordance — never a silent fallback to all accounts

#### Scenario: Deleted accounts prune from the stored selection

- **WHEN** an account in the stored filter selection is deleted (connection removal or local-copy deletion) and the accounts payload refreshes
- **THEN** the selection prunes to the surviving accounts (a partially-lost selection keeps its survivors — never a silent full reset), and total loss yields the explicit empty selection flowing into the "No accounts selected" presentation — the pill, the picker, and the list always agree

### Requirement: Today-anchored timeline

The transaction list SHALL be a timeline anchored at TODAY on tab open: booked history renders below (reverse-chronological by `booking_date`), and the provisional future zone renders ABOVE today — future-dated entries (pending with a future `booking_date`, scheduled entries) in their dated sections, and **undated pending entries at the absolute top** (signaling "some time ahead"). Past-dated pending entries sort chronologically like any past transaction, badged, with no special casing. Date section headers render date labels (Today/Yesterday/absolute date) and are sticky beneath the filter deck.

#### Scenario: Default anchor and future discovery

- **WHEN** the user opens the tab and future-zone entries exist
- **THEN** the list is anchored at today with the upcoming horizon divider visible above today, and scrolling up reveals the future zone

### Requirement: Upcoming horizon divider

The boundary between the future zone and settled history SHALL be an in-list divider row above today (36dp, 12% brass wash, dashed hairline borders in a brass-leaning color at a dash geometry that reads as dashed in BOTH themes — a 1dp neutral-hairline dash disappears in light mode; the dashes reinforce the brass boundary signal, bronze text): "N upcoming transactions · provisional" with a trailing "View" jump affordance (Inline Text XS, omitted on mobile — the whole row is the touch target). Tapping the row scrolls smoothly into the future zone. The divider is a permanent list item while it renders — it scrolls with the timeline, never collapses, and re-labels when viewed from the future side ("Present timeline begins below") so it always names the direction it points. (Verification note: sandbox ASPSPs emit no future-dated entries; divider verification uses fabricated future-zone rows — a documented test-data step, not a product gap.)

**The divider renders only when the boundary exists** (user ruling, post-implementation): when the current filtered set contains NO settled rows (today-or-past) — only future-zone entries — the divider SHALL be hidden entirely. A boundary between the future zone and an empty settled zone separates facts from a void: its label and affordance point at nothing, and every future row already carries its own Pending pill as the provisional-ness signal. The trigger is evaluated against the filtered set (a search matching only future rows hides the divider; the unfiltered only-future case — e.g. a fresh connection whose first rows are future-dated — is covered by the same rule), and the divider returns the moment settled rows exist. The Today pill follows the same condition (per the scroll affordances requirement): no settled rows means no today anchor, and an affordance that scrolls to a non-rendering anchor is hidden, never shown-disabled.

#### Scenario: Divider re-labels by viewing direction

- **WHEN** the user scrolls up into the future zone and looks back down at the divider
- **THEN** the divider reads "Present timeline begins below" with a downward affordance, and tapping it scrolls smoothly back toward today

#### Scenario: Divider hidden when no settled rows exist

- **WHEN** the filtered set contains only future-zone entries (a search matching only future rows, or a connection whose visible rows are all future-dated)
- **THEN** the divider and the Today pill render NOT AT ALL — no boundary exists between the future zone and an empty settled zone, and no affordance points at a today anchor that does not render; both return when a settled row enters the set

### Requirement: Locale-formatted regional data

**Every region-specific datum SHALL render in the user's locale format** (user ruling, the general principle — the same localization philosophy the dashboard's amount formatting established, extended to dates and times): dates and times follow `navigator.language` via the platform's locale-aware formatting (wasmJs: `Intl.DateTimeFormat` interop) with **short forms in cramped slots** (filter pills, chips — e.g. "27.11.26") and **long forms where space allows** (date-section headers, the detail drawer — a German-locale user sees "15. September 2026", never "15 Sep 2026"); "Today"/"Yesterday" header words and all other app-authored copy remain English in this change (only the M3 picker's built-in component copy localizes, per the filter deck's DateRangePicker ruling). Internal comparisons, grouping, and storage stay on raw ISO strings — ONLY display formatting localizes. Monetary amounts keep the established account-overview contract: locale-formatted NUMBERS with an ISO currency-code suffix (`1.234,56 EUR`) — locale currency symbols remain deliberately rejected (unambiguous in multi-currency lists; user re-confirmed). **M3 component copy localizes with the browser locale** (the `DateRangePicker`'s built-in title/labels are the app's first localized UI copy — the component's coherent native behavior, accepted; forcing English copy over native formats was explicitly rejected as a half-localized worst case).

#### Scenario: German-locale date headers

- **WHEN** a browser whose `navigator.language` is German renders the timeline
- **THEN** section headers show long-form German dates ("15. September 2026") and the drawer's dates follow the same locale, while amounts render as locale-formatted numbers with ISO currency codes ("1.234,56 EUR")

### Requirement: Running balance in section headers

Date section headers SHALL carry a running balance: the projected balance at the end of that header's day, computed client-side by backward projection (the **selected accounts'** current balances minus their booked transactions after that day, per currency, stacked and decimal-aligned per the dashboard hero's mixed-currency convention — never combined across currencies). The projection **follows the working set and dies where the loaded history dies** — suppression is partitioned by filter class (user ruling, post-implementation): **account/bank filters never suppress** (they select accounts, keeping each one's history whole — the windowed stream loads the selected accounts' rows contiguously from now, so the projection over the selection is exact: a single-account view shows that account's balance, a bank group's selection shows the total held at that bank — the figure represents the selected accounts' full history); **open-ended date presets** (last 7/30 days, this month) keep the projection valid within their window, with the lower bound acting as the generalized cutoff; **active search suppresses** (the visible rows are a semantic subset — a tally of matching rows is not a balance); **closed historical custom ranges suppress** (the present is excluded — contiguity from now is broken; a custom range whose `date_to` IS today includes the present, is contiguous from now, and projects within its bounds) unless the bank supplied `balance_after_transaction` on the row (that exact figure anchors the display at that row); **the earliest loaded row is the generalized cutoff** (the hoover boundary or an active preset's lower bound — one rule): the projection is defined at every rendered header, including the earliest loaded day's own header (its end-of-day figure is computable without that day's rows — current balances minus booked transactions after that day), and no header can exist below the cutoff. Filter classes compose most-suppressively: when multiple filter classes are active, any suppressing class in the set (active search, a closed historical custom range without anchors) suppresses, subject to the anchor exemption. Where the bank provided `balance_after_transaction`, that exact figure anchors the projection for that account at that row (optional enhancement, never a display dependency). Overdrawn balances render with a leading minus in standard text color (debt is an accounting state, not an error).

In the global view the projection spans the selected live accounts; when the working set mixes live and local-copy accounts, the header SHALL carry a quiet info glyph (the hero freshness glyph's metrics) with a persistent tooltip naming the frozen amounts included per currency ("Includes local-copy balances: 1.250,00 EUR") — the glyph is hidden when the working set is live-only (the header then silently agrees with the dashboard hero) and in pure-local-copy views (every figure is frozen and rendered per the archived-record convention). Filtering to a single local-copy account projects from its frozen balance, rendered in `onSurfaceVariant`.

#### Scenario: Backward projection while scrolling

- **WHEN** the user scrolls the unfiltered global list and a day's header reaches the top of the viewport
- **THEN** the header shows the projected end-of-day balance for that day, computed from booked rows only, per currency

#### Scenario: Suppression under search

- **WHEN** a search term is active
- **THEN** section headers render date-only, with no balance figures

#### Scenario: Account filters never suppress the projection

- **WHEN** the user filters to a single account or selects the accounts of one bank (no other filter active)
- **THEN** the running balance renders — the selected accounts' projection (a single account's balance, or the total held at that bank) — and scrolling backward within the selection's loaded history projects per day exactly as in the global view

#### Scenario: Preset window keeps the balance to its bound

- **WHEN** an open-ended date preset ("Last 30 days") is active
- **THEN** the projection renders at every header within the preset's window, including the window's boundary day (the generalized earliest-loaded-row cutoff — no headers exist below it, so no date-only rule is needed)

#### Scenario: Closed custom range suppresses without an anchor

- **WHEN** a closed historical custom range is active and no bank anchor (`balance_after_transaction`) exists on the rows
- **THEN** section headers render date-only; with a bank anchor present on a row, that exact figure anchors the display at that row

#### Scenario: Mixed working set divergence indicator

- **WHEN** the account selection mixes live and local-copy accounts
- **THEN** the running balance carries the info glyph whose tooltip names the included local-copy amounts per currency; with a live-only selection the glyph is absent

### Requirement: Transaction list item

Each row SHALL be a dense two-line ledger item: a 32dp visual anchor (direction indicator: emerald-washed downward arrow for credits, plain surface upward arrow for debits, dashed-outline clock for pending), the headline (counterparty name with the graceful fallback chain: name → full counterparty IBAN → first payment-reference line → literal "Transaction"), and the metadata subline (`payment reference excerpt · account name` — the booking date is deliberately NOT a subline segment: it is redundant under the date-section headers that already locate the row's day; segments omit cleanly when absent). The amount renders right-aligned in JetBrains Mono tabular figures, decimal-aligned, with ISO currency code suffix: **credits in `emerald` with explicit `+`, debits in standard `onSurface` with explicit `-`, NEVER danger red** (routine spending is not an error). Healthy booked rows render UNMARKED (no badge — the healthy state is the absence of decoration); pending rows carry the brass "Pending" pill (clock glyph, bronze text on 12% brass wash, italic/muted amount); local-copy rows carry the "Local copy" tag with `onSurfaceVariant` figures. Amounts NEVER animate (no count-up/shimmer, per the design language's motion rules); a sync updating a pending row's amount updates the figure statically. Tapping a row expands an in-place read-only detail drawer (200ms): the full payment reference array line-by-line, all present dates (booking/transaction/value), bank and account identity, and the full Sender/Receiver IBAN — with a copy affordance.

**User-facing copy rules**: (a) the dynamic role labels "Sender"/"Receiver" replace the technical term "counterparty" everywhere a human reads (a credit's counterparty is the **Sender** — money in; a debit's is the **Receiver** — money out; the drawer labels "Sender IBAN"/"Receiver IBAN" accordingly, and the copy export uses the same role names); (b) "Payment reference" replaces Enable Banking's API term "remittance" in all user-visible text; (c) the bank reference fields (`entry_reference`, `bank_transaction_code`, and the technical-fields class per the `transaction-history` delta — the record-everything capture fields `merchant_category_code`, `reference_number`/`reference_number_schema`, `exchange_rate`, `note`, and the `other` account identification) do NOT appear in the UI — drawer or copy export — they are technical matching/ISO-code/capture data with no user meaning (user ruling: sandbox evidence shows values like "CCRD/CWDL"; bank support reads from online banking, not from a third-party app); the fields remain stored for the sync's identity/matching and the future automation engine; (d) Enable Banking API vocabulary never leaks into user-facing copy.

No per-row mutating actions exist (transaction identity is weak). Future slots (tags, automation references) are reserved in the row layout without being built.

#### Scenario: Pending row vs booked row

- **WHEN** a pending and a booked transaction render adjacently
- **THEN** the pending row carries the brass pill and muted italic amount, the booked row carries no badge, and both amounts are decimal-aligned with the booked figure in standard/credit color

#### Scenario: Amounts never animate

- **WHEN** a sync changes a pending transaction's amount while the list is visible
- **THEN** the figure updates statically with no count-up, shimmer, or slide

### Requirement: Scroll affordances and paging UX

The list SHALL page via windowed cursor fetches triggered by infinite scroll (prefetching within ~5 rows of the loaded end), with a fixed-height quiet inline loader ("Loading earlier transactions…") while a window is in flight and zero layout bounce on its mount/dismount. When the cursor is exhausted, the list terminates with the end-of-stream ledger stamp (mono, quiet, with the verified total count). A floating "Today" pill (32dp, centered above the tab bar) SHALL be available whenever the today anchor is scrolled out of view — NO distance threshold (user ruling, post-implementation: the pill is a persistent, bidirectional wayfinding affordance; a distance threshold hides it exactly when users first scroll, making the return trip hardest at the start; the earlier ~1.5-viewport threshold is withdrawn) — **except when the current filtered set contains no settled rows, in which case the pill is hidden entirely** (per the upcoming horizon divider requirement's boundary-exists condition: no settled rows means no rendered today anchor, and an affordance pointing at nothing is hidden, never shown-disabled). The pill's arrow points toward today (up from the past, down from the future); tapping returns smoothly to today. A promotion observed mid-view SHALL NOT re-sort rows under the cursor — reconciliation lands on the next refresh or tab revisit.

**End-of-list tail clearance (user ruling, the timeline's behavioral detour)**: after the end-of-stream stamp, the list SHALL carry a measured tail-clearance spacer (rendered only when the cursor is exhausted) sized to `max(the deficit, the Today pill's occlusion zone)` — the deficit being viewport height − the earliest header's height − its rows − the stamp, floored at zero; the occlusion zone being the pill's ~48dp footprint (32dp pill + 8dp offset above the tab bar + 8dp reading cushion). The list is conceptually a timeline, not a page: the standard list behavior (scroll stops at the last element) is deliberately departed from, because the running-balance mechanic requires every day's header to reach the viewport top — the earliest day included. The occlusion floor guarantees the stamp and the earliest rows scroll fully clear of the floating Today pill (the "X transactions" terminal line reads fully, never permanently occluded); blank margin beyond the measured deficit is never gratuitous — it is the accepted cost of the occlusion guarantee and of every day receiving its running balance.

#### Scenario: Infinite scroll fetches windows

- **WHEN** the user scrolls near the end of the loaded rows
- **THEN** the next window is fetched and appended with the inline loader visible meanwhile, until the stamp renders at the end

#### Scenario: The earliest day receives its running balance

- **WHEN** the user scrolls to the very end of the exhausted stream
- **THEN** the measured tail clearance lets the earliest section header pin at the top of the viewport (its closing balance renders), and the end-of-stream stamp is fully readable — never permanently occluded by the Today pill

### Requirement: Transactions state matrix

The screen SHALL specify presentations for: (1) **no banks connected** — a quiet info box with a direct "Connect a bank" action (the dashboard empty-state trigger); (2) **initial import in flight** — a centered waiting state ("Importing your transaction history…"), tab bar functional; (3) **no filter results** — a quiet panel echoing the query with a "Reset filters" action; (4) **healthy stream** — the timeline; (5) **per-bank degradation** — the affected bank's cached rows remain visible and a per-bank notice renders above the list (transient/rate-limited in brass naming the refresh or next automatic sync, consent-dead/expired in danger naming re-authorization, per the `sync-error-presentation` capability's vocabulary and copy rules — one bank's failure never smears across the list); (6) **local-copy rows** — frozen, badged, `onSurfaceVariant` figures, never a degradation; (7) **pending entries** — provisional styling per the future zone; (8) **in-flight sync** — stale-while-revalidate: rows stay readable and the metadata line shows the quiet updating indicator, no screen flash.

#### Scenario: Per-bank failure stays localized

- **WHEN** one bank's transaction fetch failed while others are fresh
- **THEN** the fresh banks' rows render normally, the failed bank's cached rows remain visible, and a single brass notice names that bank and its remedy
