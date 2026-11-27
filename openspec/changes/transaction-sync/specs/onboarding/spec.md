# onboarding Delta

## MODIFIED Requirements

### Requirement: Wizard initial-import step

The onboarding/connect wizard SHALL gain a final step after session authorization completes: after authorization and before the user's first dashboard render, the SPA SHALL show an import step that triggers the server-side initial import via `POST /api/onboarding/import-balances` (per the `balance-sync` capability's initial-import requirement — PSU context from the SPA's request), displays a brief "connecting to your bank / retrieving your data" wait state, and completes the step once the import finishes (observed via the `GET /api/accounts` in-flight flag). The initial import SHALL cover **both** balances and transactions: balances per the established requirement, and a full-history transaction hoover (`strategy=longest`, PSU headers — the user is present; the full-history window is short, Enable Banking documents it as generally around one hour after consent, so the hoover runs immediately and user-triggered, never deferred to a background run; the hoover may consume extra ASPSP calls, which is why it rides the PSU'd import rather than a background run). **The step renders confined inside the dashboard's content zone with the tab bar visible and the dashboard greeting above it** (per the design-system-theme capability's tab bar component requirement: the import run is backgroundable — the user may edit settings or connect another bank while it runs; the step persists in the zone across tab switches and returns). On import failure, the step SHALL show the failure with two actions: retry (re-calls the endpoint — the request carries the observed part-failure state so the server re-runs only the failed part: the endpoint's response reports the balance import's and the transaction hoover's outcomes separately, and the retry request names the failed part(s) to re-run) and "Continue to dashboard" (completes the step; the dashboard then presents the degraded/stale state with its retry affordance). *(This response contract refines the `balance-sync` capability's "Initial balance import at connection time" requirement — that requirement's "the run's status" becomes the two-part status of the combined import; no other observable of the established requirement changes.)* The step SHALL be transient client-side state gated by the one-shot `pendingInitialImport` signal: it is not persisted as an onboarding view position, and a page reload during or after the step routes per the normal resolver (dashboard) — the never-synced/degraded state covers an import that never completed.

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
