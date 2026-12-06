# onboarding Delta

## MODIFIED Requirements

### Requirement: Wizard initial-import step

The onboarding/connect wizard SHALL gain a final step after session authorization completes: after authorization and before the user's first dashboard render, the SPA SHALL show an import step that triggers the server-side initial import via `POST /api/onboarding/import-balances` (per the `balance-sync` capability's initial-import requirement — PSU context from the SPA's request), displays a brief "connecting to your bank / retrieving your balances" wait state, and completes the step once the import finishes (observed via the `GET /api/accounts` in-flight flag). The initial import SHALL cover **both** balances and transactions: balances per the established requirement, and a full-history transaction hoover (`strategy=longest`, PSU headers — the user is present; the full-history window is short, Enable Banking documents it as generally around one hour after consent, so the hoover runs immediately and user-triggered, never deferred to a background run; the hoover may consume extra ASPSP calls, which is why it rides the PSU'd import rather than a background run). **The step renders confined inside the dashboard's content zone with the tab bar visible and the dashboard greeting above it** (per the design-system-theme capability's tab bar component requirement: the import run is backgroundable — the user may edit settings or connect another bank while it runs; the step persists in the zone across tab switches and returns). On import failure, the step SHALL show the failure with two actions: retry (re-calls the endpoint — the request carries the observed part-failure state so the server re-runs only the failed part: the endpoint's response reports the balance import's and the transaction hoover's outcomes separately, and the retry request names the failed part(s) to re-run) and "Continue to dashboard" (completes the step; the dashboard then presents the degraded/stale state with its retry affordance). *(This response contract refines the `balance-sync` capability's "Initial balance import at connection time" requirement — that requirement's "the run's status" becomes the two-part status of the combined import; no other observable of the established requirement changes.)* The step SHALL be transient client-side state gated by the one-shot `pendingInitialImport` signal: it is not persisted as an onboarding view position, and a page reload during or after the step routes per the normal resolver (dashboard) — the never-synced/degraded state covers an import that never completed.

The session's accounts that are kept as local copies during a re-authorization merge SHALL NOT have their transactions re-fetched by the import (per the kept-as-local-copy freeze); the merge's re-pointed matched accounts DO join the import for their new consent.

#### Scenario: Import step runs before first dashboard render

- **WHEN** a user completes bank authorization and the SPA observes the one-shot `pendingInitialImport` signal with the resolver returning `dashboard`
- **THEN** the SPA shows the import step confined in the dashboard's content zone (greeting above, tab bar visible), triggers the initial import (balances and the full-history transaction hoover), and completes the step once the import finishes

#### Scenario: Import failure offers retry and continue anyway

- **WHEN** the initial import fails in part or whole (balance failure, transaction failure, or both)
- **THEN** the import step shows the failure with a retry action (re-triggering only the failed part) and a "Continue to dashboard" action; continuing completes the step and the dashboard presents the degraded/stale state

#### Scenario: Reload does not trap the user in the import step

- **WHEN** the user reloads the page during the import step (or after continuing to the dashboard)
- **THEN** the SPA routes per the normal resolver (dashboard); no persisted import-step state exists, and the dashboard's never-synced/degraded state covers an incomplete import

#### Scenario: Step applies to additional bank connections

- **WHEN** a user connects an additional bank through the add-bank entry point (the Settings bank connections section's "+ Connect bank" action)
- **THEN** the same import step runs for the newly authorized accounts before returning to the dashboard

### Requirement: SPA AuthProgress step

The existing requirement is modified in its back-action semantics and its consent guidance card. **Back action**: the step's back action SHALL adapt to the active flow (per the wizard flow context requirement). For initial-setup and add-bank flows the existing back action is unchanged ("Choose a different bank", wired to the cancel-linking flow). In re-authorization mode the back action SHALL be an abandon-to-dashboard affordance ("Back to dashboard", mirroring the add-mode exit) — never "Choose a different bank": bank selection blocks already-connected banks (per the SPA BankSelection step modification), including the bank being re-authorized, so the default wiring would dead-end the flow. The abandon MAY reuse the cancel-linking machinery (its stage write is a dead letter for a re-authorizing user, and it clears any stale one-shot `authError` — a beneficial cleanup). **Account-selection consequence**: the consent guidance card SHALL state the consequence of the account selection at the bank for every flow. For initial-setup and add-bank flows the card's checklist SHALL be followed by the instruction "Select every account you want to track in BankTeller. To add more accounts later, you will need to authorize this bank again." (bodySmall, `onSurface`, integrated into the guidance card — NOT a standalone DecisionBox: nothing is at stake in these flows, a warning-tier box would create unearned alarm and banner fatigue, and the guidance card is already the dedicated surface explaining the bank's consent page). For re-authorization with stored accounts, the elevated brass `ACCOUNT SELECTION NOTICE` (per the `account-overview` capability's bank-scoped consent health requirement) remains the consequence carrier — a Tier 3 DecisionBox is reserved for consequential choices where stored data is at risk.

**SANDBOX catalog gating (race fix)**: in SANDBOX mode the forward button's enablement SHALL be gated on the sandbox bank being resolvable (`authProgressSandboxBank != null`) while the ASPSP catalog state is `Loading` — the sandbox-credentials popup opens synchronously in the click handler and silently no-ops when the catalog has not landed, so an enabled button during catalog flight can redirect the user without the credentials (the original bug, narrowed to a timing window; the failure-retry path re-exposes it on every attempt). The button SHALL stay MOUNTED in all states (the step's footprint rule — zero layout shift); gating affects `enabled` only. **In-button wait (the single feedback location)**: while gated (catalog flight in SANDBOX mode) or while `POST /api/auth` is in flight (the initial call, a cold-boot stage-restore click, or a failure-retry click, all environments), the disabled forward button SHALL prepend `WaitingIndicator.Inline` (16dp brass ring, 2.0dp stroke) inside its content — leading the always-visible label with an 8dp gap, entering and leaving with a ~150ms fade; the button keeps its height and shape and is never unmounted, collapsed, or replaced, and while waiting its width grows by the indicator's 24dp with the right-aligned footer edge fixed (user ruling, post-implementation: reserving a permanent indicator slot inside every action button would alter every button's footprint app-wide for a transient wait — the footprint rule forbids gratuitous reservation, so the transient 24dp growth is the honest form; the enabled button never shows the indicator) (the §8.5 carve-out: the prohibition covers unmounting, collapsing, and replacing, never a leading indicator inside the mounted button — the in-button wait pattern, Pattern B of the wait-pattern boundary rule). This one mechanism is the step's ONLY wait feedback — no panel-slot placeholder card, no secondary status row (both models from earlier revisions are withdrawn; the design document records the withdrawal history). **Tooltips**: only on the disabled button, one per wait state — catalog flight: "Loading bank details…"; auth call in flight (initial or retry): "Contacting \<Bank Name\>…" ("Contacting your bank…" when the name is unresolved). Both glanceable (short-dismiss). The ENABLED button never carries a tooltip in any state (the tooltip justification principle — a labeled, enabled button that does what its label says needs none; the designer round-3 ruling's re-proposed enabled-state tooltips are explicitly overridden by this principle). **Catalog failure**: when the catalog state resolves to `Error` or the sandbox bank resolves to null, the panel slot SHALL render a failure card in the `SandboxCredentialsPanel`'s `OutlinedCard` frame — eyebrow "SANDBOX ACCESS" (`brassText`), honest copy ("Sandbox test credentials could not be loaded. You can view test credentials directly in the Enable Banking documentation."), and the existing `DocsLink` component to the Enable Banking sandbox documentation — and the forward button SHALL enable ungated with NO prepended spinner and NO tooltip (a catalog failure never dead-ends the step; the manual path keeps the user operable; the failure card carries the caveat). **Semantics**: the in-button indicator carries progressbar semantics (`progressBarRangeInfo` set to indeterminate — `Role.Progressbar` does not exist at this Compose version; the indicator applies what `progressSemantics()` sets); the disabled button's state description reads its wait copy.

#### Scenario: First-time authorization explains the selection consequence

- **WHEN** the AuthProgress step renders during initial setup or an add-flow
- **THEN** the consent guidance card instructs the user to select every account they want to track and states that adding more accounts later requires authorizing the bank again

#### Scenario: Re-authorization back action abandons to the dashboard

- **WHEN** the user activates the back action on the AuthProgress step in re-authorization mode
- **THEN** the SPA abandons the flow and returns to the dashboard — never to bank selection, where the bank being re-authorized is blocked

#### Scenario: Non-re-auth flows keep the existing back action

- **WHEN** the user activates the back action on the AuthProgress step during initial setup or an add-flow
- **THEN** the existing "Choose a different bank" behavior (cancel-linking) is unchanged

#### Scenario: Gated button during catalog flight (race regression)

- **WHEN** the auth-progress step renders in SANDBOX mode while the ASPSP catalog is `Loading`
- **THEN** the forward button renders disabled with the prepended in-button spinner and the "Loading bank details…" tooltip — clicking is impossible, so no redirect can skip the credentials popup, and no other spinner renders on the step

#### Scenario: Catalog failure enables the manual path

- **WHEN** the ASPSP catalog resolves to `Error` (or the sandbox bank resolves to null) in SANDBOX mode
- **THEN** the panel slot renders the failure card with the honest copy and the Enable Banking documentation link, and the forward button enables ungated with no spinner and no tooltip — the flow proceeds with the manual path visible

#### Scenario: In-flight auth call shows the in-button spinner

- **WHEN** `POST /api/auth` is in flight on the auth-progress step (the initial call, a cold-boot stage-restore click, or a failure-retry click — any environment)
- **THEN** the forward/retry button is disabled with the prepended spinner and the "Contacting <Bank Name>…" tooltip, the surrounding step content stays visible, and when the call completes the spinner fades out with no layout shift

#### Scenario: The enabled button never carries a tooltip

- **WHEN** the forward button is enabled in any state (catalog resolved, catalog-failure fallback, redirect armed)
- **THEN** it renders with its label only — no spinner, no tooltip — per the tooltip justification principle

