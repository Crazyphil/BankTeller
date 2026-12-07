# Spec Delta

## MODIFIED Requirements

### Requirement: SPA BankSelection step

The existing requirement's selection routing gains an environment branch ahead of the linked-state branch: when the registration environment is known to be `SANDBOX` (in-session from the registration selection, or from the state endpoint's `environment` field on a cold boot), selecting a bank SHALL advance directly to the AuthProgress step — the link-first path never applies to sandbox (account linking is a production-only entitlement; sandbox access is free without linking, and the whitelist is always empty). The `linked_banks` selection-routing remains active and environment-independent (a production user selecting an already-linked bank skips linking as before). The SPA SHALL NOT guess sandbox: an unknown environment (null) keeps the link-first path.

For every selection path that skips LinkingProgress, the SPA SHALL complete local bank/account-type validation and navigate to AuthProgress BEFORE initiating `POST /api/auth`. The direct-to-authorization forward action SHALL NOT hold BankSelection visible while the auth request is in flight, and the auth response SHALL NOT perform the navigation. This timing rule applies to sandbox selection, an already-linked bank selected from the plain list, and the resume card. A production or unknown-environment selection that requires account linking keeps the existing `POST /api/link-accounts` → LinkingProgress path unchanged.

The step SHALL block the selection of banks that are already connected — a bank holding an `eb_sessions` row (exposed per entry via the bank listing endpoint's `connected` flag) renders disabled with an explanation that the bank is already connected and that its account set can be extended by refreshing the bank's authorization (the Settings bank connections section's per-bank "Refresh authorization" action, per the `bank-connection-management` capability — the consent-dead and expired notices remain the dashboard's triggers for the same reason-agnostic path). One bank holds exactly one authorization: the account selection made during authorization is a filter on that consent, and BankTeller shows exactly what the authorization returns — a second authorization for a connected bank is never started through bank selection (it silently replaced the previous session's accounts when a narrower selection was made). The block applies in every context the step is shown (during onboarding it never fires — no sessions exist yet); the `linked_banks` selection-routing applies only to banks that are not yet connected. The consent-dead re-authorization path does not pass through bank selection (it enters the wizard directly at the auth-progress step, per the `account-overview` capability's consent health requirement).

The step's bank list SHALL fill the wizard's flexible content zone (per the `design-system-theme` capability's WizardScaffold three-zone layout requirement — no height cap) and carry the `LedgerScrollbar` overlay affordance (per the LedgerScrollbar requirement) so long institutional lists are fast to navigate — the list is the step's single scrollable, the search input and orientation line remain pinned above it, and the thumb is draggable.

#### Scenario: Sandbox selection skips linking
- **WHEN** a sandbox user selects a bank at the BankSelection step
- **THEN** the SPA advances directly to AuthProgress; no linking step is shown or required

#### Scenario: Unknown environment keeps the link-first path
- **WHEN** the state endpoint reports `environment: null` (lookup failed) and the user selects a bank not in `linked_banks`
- **THEN** the SPA keeps the link-first path — it never guesses sandbox

#### Scenario: Already-connected bank is blocked
- **WHEN** the BankSelection step renders a bank whose `connected` flag is true
- **THEN** the entry is disabled with the already-connected explanation; the user cannot start a second authorization for that bank through bank selection

#### Scenario: Bank list shows the overlay scrollbar
- **WHEN** the bank list exceeds the content zone's height
- **THEN** the LedgerScrollbar thumb appears during scrolling and is draggable for fast navigation

#### Scenario: Direct-to-authorization selection navigates before the request
- **WHEN** a sandbox selection, an already-linked selection, or a resume-card continuation passes validation and its `POST /api/auth` request remains in flight
- **THEN** AuthProgress is already displayed with its auth-in-flight button treatment; BankSelection is not held visible until the response and no LinkingProgress step is interposed

#### Scenario: Link-first selection is unchanged
- **WHEN** a production or unknown-environment user selects a bank that is not already linked
- **THEN** the SPA initiates account linking from BankSelection and enters AuthProgress only after linking subsequently completes; the navigate-first auth rule does not bypass LinkingProgress

### Requirement: SPA LinkingProgress step
The existing requirement is modified: the SPA SHALL keep the LinkingProgress screen as the in-session step after `POST /api/link-accounts` (open linking page in a new tab), and it SHALL remain a resume point **within a session** — including the cold-boot case: when the server-resolved route is `linking_progress` (a stored `linking_progress` stage honored by the resolver — see the gate requirement), the SPA restores the LinkingProgress step in resume mode with the stored bank triple, including when `linking_completed == false` (the app is still `inactiveNeverLinked` mid-link). **Auth-callback failures do not resume here**: when the resolved route is `auth_progress` with `auth_failed=true` the SPA shows the AuthProgress step instead (per the SPA AuthProgress step requirement), so the failure is displayed where the retry lives. At the **login gate**, the `(linking_completed=true, auth_completed=false)` state SHALL NOT route here: the session state always only ENHANCES the server state, it never replaces it — once the server side can tell that linking has completed, the user routes to the auth step immediately, no matter that the fine-grained stage says the linking page was last shown. A linked-but-never-authorized user therefore resumes at the **resume card** for the stored bank when no usable stage is stored (see the gate requirement), and a previously-authorized user routes to the Dashboard; when a `linking_progress` stage IS stored and its bank is the linked one, the resolver PROMOTES the route to `auth_progress` (the stage triple feeds the auth step exactly like a stored `auth_progress` stage — the same coarse server-state level, refined by the session data); when the stage's bank is NOT the linked one (an in-flight link of a different bank), the stage is ignored — the resume card for the linked bank is the safe destination (authorizing the unlinked stage bank would fail at EB's side).

The step SHALL be an auto-polling waiting experience (per the `linking-session-polling` capability): while the step is active, the SPA polls `GET /api/onboarding/linking-session-status` every 5 seconds with **no poll cap** (the page waits indefinitely, consistent with the email-link waiting phase) and renders one of seven states:

1. **Waiting** (poll state `waiting`, the initial state): a calm waiting layout inside the `WizardScaffold` frame — the standard `WaitingIndicator` spinner, a status heading, reassurance copy, and the "Re-open linking page" affordance (a quiet action inside a subdued info box) so the user can recover from accidentally closing the linking tab. While the linking tab has not yet been opened (the fresh entry), the forward slot carries the "Open linking page" primary button (per the Linking Open/Re-open Flow requirement); once the tab has been opened, the forward button slot SHALL be empty — the manual check button is hidden while polling is healthy. The waiting copy SHALL NOT claim the user can close the tab and return later (mid-linking state is not recoverable after session expiry — it is server-side indistinguishable from "bank selected"); the copy is limited to what is true in every reachable situation: the page waits and advances automatically once linking is confirmed.
2. **Confirming** (poll state `confirming`, non-terminal): the same spinner layout as waiting, but the heading and reassurance switch to completed-but-confirming copy ("Linking completed — confirming the connection…", "This usually takes just a few seconds.") — the waiting copy ("Waiting for you to complete the linking steps…") is stale the moment the user has completed them, and showing it for a potentially 30+-second confirmation window risks "did my completion not register?" panic. The forward slot is empty; the "Re-open linking page" affordance stays available (re-opening the linking page re-enters EB's `AuthDone` redirect — the recovery path when the linking tab was closed before the EB callback fired). The SPA keeps its normal poll cadence through this state; the server owns the confirmation retry schedule (per the `linking-session-polling` capability).
3. **Done → auto-advance** (poll state `done`): the SPA SHALL stop polling and navigate directly to AuthProgress BEFORE initiating `POST /api/auth` with the bank triple, using the standard step transition — no intermediate confirmation UI, no user action, and no success-triggered second navigation. The auth request's wait belongs to AuthProgress.
4. **Done but unconfirmed** (poll state `unconfirmed`): the SPA stops polling and shows the manual check button ("I've completed linking") in the forward slot with an honest explainer that the automatic confirmation did not succeed within its retry window (the server attempted for 2 minutes) — today's manual behavior as the fallback. No automatic re-check after this point.
5. **Cancelled** (poll state `cancelled`): the SPA stops polling and shows a failure panel mirroring the AuthProgress failure-panel pattern (error-tinted `DecisionBox`) with the `cancelled` error-kind copy family (mirroring the auth flow's user-cancellation copy): the linking was cancelled at the bank or consent screen before it was completed, no accounts were linked and no data was shared — with a "Try linking again" action in the forward slot that calls the re-link flow (fresh `POST /api/link-accounts`, fresh authorization URL and sessionid, new tab) and returns the step to the waiting state.
6. **Failed** (poll state `failed`): the SPA stops polling and shows the same failure-panel structure with the `technical` error-kind copy family (mirroring the auth flow's server-failure copy): the linking could not be completed, the user did nothing wrong, this is usually a temporary disruption on Enable Banking's or the bank's side — with the same "Try linking again" action in the forward slot (same re-link flow, same return to waiting).
7. **Unavailable** (poll state `unavailable`): the SPA stops polling and silently renders the static manual screen — the same manual actions as the pre-change screen, composed mode-dependently (fresh mode: "Open linking page" primary button in the forward slot and the new-tab explainer; resume/re-open mode: resume one-liner, the re-open quiet action, and the manual check button in the forward slot — the manual check is not offered before the linking tab has been opened, when completion is not yet possible). No error banner: the user cannot fix the polling internals and the manual flow is fully functional.

Polling SHALL stop on: any terminal poll state (`done`, `unconfirmed`, `cancelled`, `failed`, `unavailable` — the `confirming` state is NOT terminal and the loop continues through it at the normal cadence), leaving the step (back navigation / cancel-linking), and view-model disposal. A transient failure of the poll request itself (network blip, timeout) SHALL NOT stop the loop — the SPA keeps polling, and only a received `unavailable` state ends it (mirroring the registration-progress poll convention); a single dropped request must not silently strand the user on the manual screen. The manual check button, wherever shown, calls the existing `GET /api/onboarding/link-status` on demand — that endpoint and its semantics are unchanged. A successful manual completion SHALL navigate to AuthProgress before initiating `POST /api/auth`, exactly like the `done` auto-advance. The re-link flow's poll window is unchanged: the poll remains stopped during `POST /api/link-accounts`, success arms Waiting against the fresh sessionid without starting the poll, and only opening the fresh linking tab restarts polling. The step SHALL also render the advisory bank-status commitment warning (per the `aspsp-availability-status` capability, touchpoint 2) at the top of the frame below the headline, above the waiting content, when the selected psu_type's status is non-green — linking uses the same per-bank mechanisms as authorization, so the same advisory warning is warranted; the psu_type is already fixed at this step, so the type-specific copy always applies when a status entry exists.

#### Scenario: Waiting-state forward slot is tab-opened-dependent
- **WHEN** the step is active and the poll returns `waiting`
- **THEN** the SPA renders the waiting layout (spinner, heading, reassurance copy, re-open link); the forward slot carries the "Open linking page" primary button while the linking tab has not yet been opened, and is empty once it has — no manual check button is offered while polling is healthy

#### Scenario: Re-open link is always available while waiting
- **WHEN** the user accidentally closes the linking tab during the waiting state
- **THEN** the "Re-open linking page" affordance is present in the waiting layout and re-opens the linking page without interrupting the polling loop

#### Scenario: Confirming state shows completed-but-confirming copy
- **WHEN** the poll returns `confirming` (the EB AIS session reported `AuthDone`; the whitelist confirmation has not yet succeeded)
- **THEN** the SPA renders the spinner layout with the confirming heading ("Linking completed — confirming the connection…") and keeps polling at the normal cadence — the state is not terminal, and the forward slot stays empty with the re-open affordance available

#### Scenario: Auto-advance on confirmed done
- **WHEN** the poll returns `done` and the subsequent `POST /api/auth` remains in flight
- **THEN** the SPA has stopped polling and navigated directly to AuthProgress before the request began, where the auth-in-flight button treatment is visible — no intermediate confirmation UI, no user action, and no later success-triggered navigation

#### Scenario: Unconfirmed done shows the manual fallback after the retry window
- **WHEN** the poll returns `unconfirmed` (the server's automatic confirmation attempts exhausted their 2-minute budget)
- **THEN** the SPA stops polling and shows the manual check button with the explainer that the automatic confirmation did not succeed within its retry window; no automatic re-check is performed after this point

#### Scenario: Cancelled shows the failure panel with retry
- **WHEN** the poll returns `cancelled`
- **THEN** the SPA stops polling and shows the error-tinted failure panel with the `cancelled`-kind copy ("cancelled at the bank or consent screen before it was completed, no accounts linked, no data shared") with a "Try linking again" action; clicking it starts a fresh link attempt and returns the step to the waiting state

#### Scenario: Failed shows the technical failure panel with retry
- **WHEN** the poll returns `failed`
- **THEN** the SPA stops polling and shows the same error-tinted failure-panel structure with the `technical`-kind copy ("linking could not be completed, you did nothing wrong, usually a temporary disruption on Enable Banking's or the bank's side") with the same "Try linking again" action; clicking it starts a fresh link attempt and returns the step to the waiting state

#### Scenario: Poll unavailable silently degrades to the manual screen
- **WHEN** the poll returns `unavailable`
- **THEN** the SPA stops polling and renders the static manual screen (explainer, re-open link, manual check button) with no error banner — behaviorally identical to the pre-change screen

#### Scenario: No poll cap
- **WHEN** the user leaves the tab open on the waiting state for an extended period (e.g. overnight)
- **THEN** the SPA continues polling at the same cadence with no timeout, cap, or urgency-indicating UI

#### Scenario: Waiting copy makes no close-tab claims
- **WHEN** the waiting state renders
- **THEN** no copy claims the user can close the tab and return later — the copy states only that the page waits and advances automatically once linking is confirmed

#### Scenario: Polling stops on step exit
- **WHEN** the user leaves the LinkingProgress step (back navigation or cancel-linking) in any poll state
- **THEN** the polling loop is terminated and no further poll requests are sent

#### Scenario: Auth-callback failure does not resume at LinkingProgress
- **WHEN** the SPA loads and `GET /api/onboarding/state` returns `(linking_completed=true, auth_completed=false, auth_failed=true)`
- **THEN** the SPA routes to the AuthProgress step (not LinkingProgress) so the failure message and the retry are displayed where the user left off

#### Scenario: Login gate does not route linked-but-never-authorized to LinkingProgress
- **WHEN** the SPA loads at login and `GET /api/onboarding/state` returns `(linking_completed=true, auth_completed=false, auth_failed=false)` and no `linking_progress` stage is stored
- **THEN** the gate routes to the resume card for the stored bank (not LinkingProgress) — LinkingProgress resume applies only within a session (stored stage)

#### Scenario: Cold boot mid-linking restores LinkingProgress and resumes polling
- **WHEN** the SPA cold-boots within a session with a stored `linking_progress` stage (with a stored sessionid) and `linking_completed == false` (the app is still `inactiveNeverLinked`)
- **THEN** the gate restores the LinkingProgress step in resume mode with the stored bank triple and the polling loop starts against the stored sessionid — not ActivationGuide, not the resume card

#### Scenario: Stored linking_progress with linking completed promotes to the auth step
- **WHEN** the SPA cold-boots with a stored `linking_progress` stage, `linking_completed == true`, and the stage's bank is the linked one (the link completed — e.g. a page refresh after success)
- **THEN** the resolver routes to `auth_progress` immediately — the server state outranks the fine-grained stage (the session state enhances, never replaces); the user lands on the auth step with the stored bank triple, no linking-page flash and no poll round-trip

#### Scenario: Stored linking_progress for a different, unlinked bank is ignored
- **WHEN** the SPA cold-boots with a stored `linking_progress` stage whose bank is NOT in the whitelist (an in-flight link of a second bank) while `linking_completed == true` via another bank
- **THEN** the stage is ignored and the resolver falls through to the resume card for the linked bank — authorizing the unlinked stage bank would fail at EB's side

#### Scenario: Successful manual completion navigates before authorization
- **WHEN** the manual link-status check reports completion and the subsequent `POST /api/auth` remains in flight
- **THEN** the SPA displays AuthProgress with its auth-in-flight button treatment before the request completes; it does not hold LinkingProgress visible until the auth response

#### Scenario: Re-link retry preserves the stopped-poll window
- **WHEN** a cancelled or failed linking attempt starts a fresh `POST /api/link-accounts`
- **THEN** polling remains stopped throughout that request, success only arms Waiting against the fresh sessionid, and polling restarts only when the user opens the fresh linking tab

### Requirement: SPA AuthProgress step

The existing requirement is modified in its authorization-arrival timing, immediate initiation-failure presentation, back-action semantics, and consent guidance card. **Back action**: the step's back action SHALL adapt to the active flow (per the wizard flow context requirement). For initial-setup and add-bank flows the existing back action is unchanged ("Choose a different bank", wired to the cancel-linking flow). In re-authorization mode the back action SHALL be an abandon-to-dashboard affordance ("Back to dashboard", mirroring the add-mode exit) — never "Choose a different bank": bank selection blocks already-connected banks (per the SPA BankSelection step modification), including the bank being re-authorized, so the default wiring would dead-end the flow. The abandon MAY reuse the cancel-linking machinery (its stage write is a dead letter for a re-authorizing user, and it clears any stale one-shot `authError` — a beneficial cleanup). **Account-selection consequence**: the consent guidance card SHALL state the consequence of the account selection at the bank for every flow. For initial-setup and add-bank flows the card's checklist SHALL be followed by the instruction "Select every account you want to track in BankTeller. To add more accounts later, you will need to authorize this bank again." (bodySmall, `onSurface`, integrated into the guidance card — NOT a standalone DecisionBox: nothing is at stake in these flows, a warning-tier box would create unearned alarm and banner fatigue, and the guidance card is already the dedicated surface explaining the bank's consent page). For re-authorization with stored accounts, the elevated brass `ACCOUNT SELECTION NOTICE` (per the `account-overview` capability's bank-scoped consent health requirement) remains the consequence carrier — a Tier 3 DecisionBox is reserved for consequential choices where stored data is at risk.

**Unified arrival and immediate failure**: every in-session authorization initiation SHALL display AuthProgress before `POST /api/auth` begins, including sandbox and already-linked selections, resume continuation, LinkingProgress automatic/manual completion, re-authorization, and retry. A successful initiation response SHALL only arm the redirect URL on the already-displayed step; it SHALL NOT navigate. A first entry SHALL wait for the user's explicit Continue gesture before redirecting, while existing retry/cold-stage clicks retain their armed follow-through. If the initiation request itself fails, the SPA SHALL remain on AuthProgress and show the existing kind-based failure panel using the `technical` copy family with its retry action; the failure SHALL NOT be returned to BankSelection or LinkingProgress as a raw link error, and the raw provider/client message SHALL NOT be rendered as a second error line. Retrying clears the failure for the duration of the new attempt and uses the same in-button wait. Callback-originated failures, cold-boot no-auto-start behavior, and post-callback dashboard notices are unchanged.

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

#### Scenario: Every in-session arrival is navigate-first
- **WHEN** any in-session entry starts `POST /api/auth` and the response is still pending
- **THEN** AuthProgress is already the visible step with its readable content mounted and the disabled forward button showing the in-button wait; the eventual success response arms Continue without performing another navigation

#### Scenario: Immediate initiation failure uses the AuthProgress failure panel
- **WHEN** `POST /api/auth` fails after a direct selection, linking completion, re-authorization, or retry
- **THEN** the user remains on AuthProgress and sees the technical kind-based failure panel with a working retry, not a raw link error on the originating step or a second raw error line

#### Scenario: Retry from an immediate initiation failure keeps the same contract
- **WHEN** the user activates retry after an immediate initiation failure and the new request is in flight
- **THEN** the failure clears for the attempt, the same step shows the in-button wait, and success follows the existing armed redirect flow without returning to the originating step

#### Scenario: First arrival still requires explicit Continue
- **WHEN** a first sandbox, already-linked, resume, or LinkingProgress entry receives a successful auth response
- **THEN** the redirect URL only enables "Continue to your bank"; the SPA does not redirect until the user clicks it, and a sandbox popup still opens synchronously from that click
