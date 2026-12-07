# onboarding Specification

## Purpose

Server endpoints and routes that drive the Enable Banking onboarding flow: status detection, redirect URL derivation, email-link start/callback/wait, completion (registration + verification), credential reset, static privacy/terms pages, and SPA-driven onboarding gate detection.

## Requirements

### Requirement: Onboarding status endpoint
The system SHALL expose an authenticated endpoint `GET /api/onboarding/status` reporting Enable Banking credential presence and the application's lifecycle state, derived from the control-plane application list (see the `eb-application-status` capability) — NOT from the data-plane `verifyApplication` call. When credentials (the `eb_application` row's `application_id` + `private_key` — see the `database` capability) are absent, the endpoint SHALL report `enableBankingConfigured: false` with no state. When credentials exist, the endpoint SHALL derive the state via the control-plane path (refresh token → fresh idToken → application list lookup) and report:

- `enableBankingConfigured: true` and the derived `appState` (`"deleted" | "inactiveNeverLinked" | "inactiveButLinked" | "active"`), plus the informational `pendingAction` (nullable string) when the state could be determined.
- `enableBankingConfigured: true` with an unverified/unknown state (no `appState`) when the control-plane path fails (refresh failure, CP API error, unparseable response) — the endpoint SHALL NOT report `deleted` on failure.

The endpoint SHALL NOT blank stored credentials under any derived state (no auto-reset). The `enable_banking_previously_active` marker is retired: the endpoint SHALL NOT read or write it, and a stale value in `system_config` SHALL be ignored. The response SHALL NOT include the `previouslyActive` or `verified` fields (`verified` is removed: its data-plane-validation meaning is obsolete on the CP path, and `verified:false` → EmailEntry SPA routing would mis-route users on every CP outage). The existing 30 s status cache is preserved; failures are cached for the same 30 s TTL (single cache, no separate failure class).

#### Scenario: Credentials present but refresh token absent
- **WHEN** `GET /api/onboarding/status` is called with application credentials present but the `refresh_token` column absent (the CP path cannot run)
- **THEN** the response reports `enableBankingConfigured: true` with no `appState` (unknown state); the SPA's `requires_relogin` handling (from the onboarding state endpoint) routes the user to EmailEntry

#### Scenario: Active application
- **WHEN** `GET /api/onboarding/status` is called and the control-plane lookup finds the app present with `active: true`
- **THEN** the response reports `appState: "active"` and no credentials are modified

#### Scenario: Deleted application
- **WHEN** `GET /api/onboarding/status` is called and the stored application id is absent from the control-plane list
- **THEN** the response reports `appState: "deleted"` and no credentials are modified — the SPA routes the user back to re-registration

#### Scenario: Register then immediately delete
- **WHEN** a user registers an app and deletes it before it was ever active, then the SPA checks the status
- **THEN** the response reports `appState: "deleted"` (not `inactiveNeverLinked`) — the wizard falls back to "create a new app"

#### Scenario: Fresh registration pending linking
- **WHEN** the control-plane lookup finds the app present with `active: false` and no `whitelisted_accounts`
- **THEN** the response reports `appState: "inactiveNeverLinked"` — the SPA routes to ActivationGuide

#### Scenario: Linked but inactive (EB-side deactivation)
- **WHEN** the control-plane lookup finds the app present with `active: false` and a non-empty `whitelisted_accounts`
- **THEN** the response reports `appState: "inactiveButLinked"` — the SPA shows a non-blocking status note and still attempts data fetching

#### Scenario: Control-plane failure reports unknown, not deleted
- **WHEN** the idToken refresh or the control-plane list call fails, or the response cannot be parsed
- **THEN** the response reports an unverified/unknown state (no `appState`) and SHALL NOT report `deleted`

#### Scenario: Credentials absent
- **WHEN** `GET /api/onboarding/status` is called and `enable_banking_application_id` or `enable_banking_private_key` is missing
- **THEN** the response reports `enableBankingConfigured: false` and no control-plane call is made

### Requirement: Redirect URL derivation endpoint
The system SHALL expose an authenticated endpoint `GET /api/onboarding/enable-banking/redirect-url` that derives the default callback / redirect URL from the incoming request using the `X-Forwarded-Proto` header (falling back to the request scheme) and the `X-Forwarded-Host` header (falling back to the `Host` header), producing a URL of the form `<scheme>://<host>/enable-banking-callback`. The response SHALL return the derived URL so the SPA can pre-fill the editable redirect-URL field at the RegistrationReview step (after the email-link callback is captured). The user-confirmed value (derived or overridden) SHALL be sent with the completion request and used as the `redirect_urls` value in the application registration call and stored under `enable_banking_redirect_url` upon successful onboarding completion. Enable Banking only redirects to pre-registered URLs, so the user MUST be able to correct a wrongly-derived value before registration. Note: the same derived value is also used by the server as the GIT `continueUrl` at the start call (locked in when the email is sent); the user's override at the RegistrationReview step affects only the EB-registered `redirect_urls` (for future PSU consent flows), not the already-completed GIT flow.

#### Scenario: Redirect URL derived behind a reverse proxy
- **WHEN** the request carries `X-Forwarded-Proto: https` and `X-Forwarded-Host: bankteller.example.com`
- **THEN** the derived callback URL is `https://bankteller.example.com/enable-banking-callback`

#### Scenario: Redirect URL derived without a proxy
- **WHEN** the request has no forwarded headers and arrives at `http://localhost:8080`
- **THEN** the derived callback URL is `http://localhost:8080/enable-banking-callback`

#### Scenario: User override takes precedence
- **WHEN** the user reviews the pre-filled derived redirect URL at the RegistrationReview step (after the email-link callback has been captured) and changes it before submitting the completion request
- **THEN** the user-supplied value is stored as `enable_banking_redirect_url` and used as `redirect_urls` in the registration call instead of the derived value; the GIT `continueUrl` already used the derived value at the start call and is unaffected

### Requirement: Onboarding initiation endpoint

The system SHALL expose an authenticated endpoint `POST /api/onboarding/enable-banking/start` that accepts ONLY the user's Enable Banking email address. The system SHALL NOT ask for environment, redirect URL, or production registration fields at this point — they are collected at the completion step (after authentication succeeds) just before registration runs, so that mid-flow interruptions (e.g. email-link timeout) do not waste the user's input. The system SHALL generate a random `state` token, persist a flow record keyed by that token (kind `email_link`, bound to the authenticated owner — containing the email and a slot for the captured `oobCode`; see the persisted flow records requirement), derive the redirect URL from the request's forwarded headers, and call the Google Identity Toolkit `getOobConfirmationCode` endpoint with the derived redirect URL (with the `state` token appended as a query parameter) as `continueUrl` to trigger Enable Banking to send a login email. The response SHALL return the `state` token so the SPA can use it for the wait poll, and confirm that the login email was sent. The derived redirect URL used for the GIT `continueUrl` MAY also be returned in the response so the SPA can display it at the EmailEntry step as informational text (the user can spot a misconfigured proxy before the email link is clicked).

#### Scenario: Start onboarding with valid email
- **WHEN** an authenticated user calls `POST /api/onboarding/enable-banking/start` with a valid email
- **THEN** the system generates a `state` token, persists the `email_link` flow record (email payload) bound to the owner, derives the redirect URL from the request's forwarded headers, calls GIT `getOobConfirmationCode` with the derived redirect URL (containing the `state` token) as `continueUrl`, and returns the `state` token plus confirmation that the login email was sent

#### Scenario: Invalid email rejected
- **WHEN** an authenticated user calls `POST /api/onboarding/enable-banking/start` with a malformed email address
- **THEN** the system returns a validation error

### Requirement: Email-link callback route

The existing requirement is modified in the auth-callback success path only; the email-link and auth-failure branches are unchanged. On a successful `authorizeSession`, the route SHALL persist the consent expiry and the ASPSP metadata alongside the existing session and account rows: the `eb_sessions` row gains `valid_until` (the `access.valid_until` value from `AuthorizeSessionResult.Ok` — the authoritative Enable Banking timestamp, stored verbatim, never recomputed), `logo` (the ASPSP logo URL staged at auth-initiation time in the flow record's payload — see the auth initiation endpoint modification), and `bic` (the ASPSP BIC staged at auth-initiation time in the flow record's payload — the same mechanism; the authorize response itself cannot supply it, per the auth initiation endpoint modification). The atomic merge transaction extends accordingly: the new session row carries all three values. Accounts of the previous same-bank session that are missing from the new authorization SHALL NOT be deleted — they are re-pointed to the new session row as kept-as-local-copy accounts (`in_consent = 0`, per the `database` capability's local-copy accounts requirement), their `balances` rows surviving untouched; the deletion of the previous same-bank session still deletes that session's `sync_log` rows (per the `database` capability's cleanup requirement). The merge SHALL report the missing-accounts set (the kept-as-local-copy accounts) to the SPA via a one-shot informational signal (per the `bank-connection-management` capability's missing-accounts dialog requirement), set at the auth callback alongside `pendingInitialImport` and carried — and cleared — by the next `GET /api/accounts` response (the callback's own response is the SPA bundle, not JSON, so it cannot carry the set; the signal is informational, not pending-choice state: the keep has already happened, so the SPA renders the missing-accounts dialog — a post-import notice with a destructive option, not a gate).

Additionally, on auth-callback success the route SHALL set a one-shot `pendingInitialImport` signal — stored in the flow record's outcome (see the session-independent auth-callback requirement), consumed by the SPA to show the wizard's initial-import step (per the `balance-sync` capability's initial-import requirement). The signal is cleared on import completion, "Continue to dashboard", or the next `GET /api/onboarding/state` read; it is not an onboarding view position.

**Email-link flow persistence:** the email-link flow's in-flight context (email, redirect URL, captured `oobCode`, cached tokens, status) SHALL be persisted in the flow-record framework (shared with the auth flow) instead of the in-memory service map — one storage mechanism for both redirect flows. The owner-binding, status-transition, and lazy-TTL semantics are unchanged; the email-link flow gains restart survival (a restart mid-registration no longer orphans the flow). The `REREGISTER_STATE` pseudo-state remains a special case, not a flow record.

#### Scenario: Auth callback success persists consent expiry and logo
- **WHEN** the auth callback branch completes `authorizeSession` successfully
- **THEN** the persisted `eb_sessions` row carries `valid_until` (from `access.valid_until`), `logo`, and `bic` (both from the flow record's auth-initiation staging), in addition to the existing fields

#### Scenario: Auth callback success sets the import signal
- **WHEN** the auth callback branch completes `authorizeSession` successfully
- **THEN** the flow record's outcome carries the one-shot `pendingInitialImport` signal for the SPA's import step

#### Scenario: Re-authorization cleans up dependent rows
- **WHEN** a re-authorization replaces a previous same-bank session and accounts of the old session are missing from the new authorization
- **THEN** those accounts are re-pointed to the new session row with `in_consent = 0` (their `balances` rows survive untouched), the old session's `sync_log` rows are deleted in the same transaction, and the merge reports the missing-accounts set via the one-shot signal consumed by the SPA's next `GET /api/accounts` fetch

#### Scenario: Email-link flow survives restart
- **WHEN** the server restarts after the email-link flow started but before the user clicked the link
- **THEN** the flow record survives and the callback completes the registration normally

#### Scenario: Owner check on wait polling
- **WHEN** the wait endpoint is polled with a state token owned by a different username
- **THEN** the request is forbidden, exactly as with the in-memory map

### Requirement: Onboarding wait endpoint
The system SHALL expose an authenticated endpoint `GET /api/onboarding/enable-banking/wait?state=<token>` that reports whether the email-link callback has been captured for the given `state` token. The endpoint SHALL validate that the `state` token belongs to the calling authenticated user (rejecting with 403 otherwise — multi-user future-proofing). The response SHALL be one of `{"status": "pending"}` (no `oobCode` captured yet), `{"status": "complete"}` (the callback has been received and the Firebase idToken is cached — auth validated), or `{"status": "auth_failed"}` (the callback was received but GIT `emailLinkSignin` failed — invalid/expired oobCode; the SPA surfaces an error and directs the user to restart onboarding). The SPA SHALL poll this endpoint every 1-2 seconds (with backoff) while in the "waiting for authentication…" state and, upon receiving `complete`, auto-advance by calling `POST /api/onboarding/enable-banking/complete` with the `state` token.

#### Scenario: Polling while callback not yet received
- **WHEN** the SPA polls `GET /api/onboarding/enable-banking/wait?state=<token>` before the user has clicked the email link
- **THEN** the response is `{"status": "pending"}`

#### Scenario: Polling after callback received (auth validated)
- **WHEN** the SPA polls `GET /api/onboarding/enable-banking/wait?state=<token>` after the callback's `emailLinkSignin` succeeded and the context is "auth validated"
- **THEN** the response is `{"status": "complete"}`, and the SPA auto-advances to the RegistrationReview step (the completion endpoint is not yet called)

#### Scenario: Polling after auth failure
- **WHEN** the SPA polls `GET /api/onboarding/enable-banking/wait?state=<token>` after the callback captured an invalid/expired `oobCode` (`emailLinkSignin` failed) and the context is "auth failed"
- **THEN** the response is `{"status": "auth_failed"}`, and the SPA surfaces an error and returns the user to the email-entry step (does not advance to RegistrationReview)

#### Scenario: State token does not belong to the calling user
- **WHEN** an authenticated user polls `GET /api/onboarding/enable-banking/wait?state=<token>` and the `state` token is bound to a different user's session
- **THEN** the system returns 403 (future multi-user safety)

### Requirement: Onboarding completion endpoint

The existing requirement is modified in its sandbox continuation semantics. Step (6)'s SPA transition (ActivationGuide, subsequently BankSelection) applies to PRODUCTION registrations. For a SANDBOX registration (auto-activated, `active: true`), the SPA SHALL NOT close the onboarding gate — it SHALL continue at the BankSelection step directly, skipping the ActivationGuide step (its two-step explanation covers account linking, which is not part of sandbox onboarding). Sandbox onboarding is complete only when the first session is authorized (per the sandbox onboarding completion requirement below), not at registration. The "Successful sandbox onboarding (auto-activated)" scenario is replaced accordingly; all other scenarios and behaviors of the requirement are unchanged.

#### Scenario: Successful sandbox onboarding continues to the connect flow
- **WHEN** the user selects environment=SANDBOX at RegistrationReview, the SPA calls `POST /api/onboarding/complete`, and the full flow succeeds with `active: true`
- **THEN** the system persists all credentials and returns a success response with `active: true`, and the SPA continues at the BankSelection step (the connect flow: bank selection → authorization → initial import) — the onboarding gate closes only after the first session is authorized

### Requirement: Onboarding credentials reset endpoint

The existing requirement is modified: the endpoint SHALL blank the Enable Banking credentials in the `eb_application` row (see the `database` capability) — the `application_id`, `private_key`, and `refresh_token` columns. The `enable_banking_previously_active` marker is retired and is no longer read by any code path; the endpoint SHALL NOT write it (a stale value, if present from a pre-change deployment, is deleted by this change's migration — see the `database` capability — and is ignored by all readers either way). The endpoint SHALL require a valid BankTeller session (unchanged).

#### Scenario: Reset clears credentials
- **WHEN** the reset endpoint is called with a valid session
- **THEN** the `eb_application` row's `application_id`, `private_key`, and `refresh_token` are blanked, and the next status check reports `enableBankingConfigured: false`

#### Scenario: Stale previously-active marker is ignored
- **WHEN** the reset endpoint is called and a stale `enable_banking_previously_active` value exists in `system_config` from a pre-change deployment
- **THEN** the reset succeeds and the stale value is neither read nor relied upon by any status or gate logic

### Requirement: Static privacy and terms pages served by BankTeller
The system SHALL serve static privacy and terms pages at `/privacy` and `/terms` (unauthenticated, public) so that PRODUCTION app registration can reference them as `privacy_url` and `terms_url` (per design D13). The pages SHALL initially contain placeholder content. They SHALL be rendered by the SPA (not as server-rendered HTML) so they inherit the app's actual Material 3 theme — per design D14, the foundation's catch-all SPA-bundle handler serves the bundle for these paths, and the SPA's public-route early-return renders the corresponding `PrivacyScreen` / `TermsScreen` composable without going through the auth gate. No dedicated Ktor route handler is needed for `/privacy` or `/terms` — the catch-all serves the bundle.

#### Scenario: Privacy page reachable
- **WHEN** an unauthenticated client requests `GET <public-redirect-host>/privacy`
- **THEN** the SPA bundle is served and the SPA renders the `PrivacyScreen` composable (HTTP 200, text/html containing the SPA bootstrap), styled consistently with the app's Material 3 theme

#### Scenario: Terms page reachable
- **WHEN** an unauthenticated client requests `GET <public-redirect-host>/terms`
- **THEN** the SPA bundle is served and the SPA renders the `TermsScreen` composable, styled consistently with the app's Material 3 theme

### Requirement: Onboarding detection on login

The existing requirement is modified in its evaluation-order summary only (the normative ladder lives in the `onboarding-view-position` capability's server-resolved onboarding route requirement, modified by this change): the sandbox auto-activation rung is removed (onboarding — production and sandbox alike — is complete only when an `eb_sessions` row exists; a session-less sandbox user routes to `bank_selection` via the whitelist rungs), and the stage branch's `auth_progress` honoring and the `auth_failed` rung carry the environment-`SANDBOX` extension. The SPA gate SHALL consume the resolver's `route` field exactly as before — no other behavior of the requirement changes.

#### Scenario: Session-less sandbox user routes to the connect flow at login
- **WHEN** a sandbox user logs in with an active application, no `eb_sessions` row, and no stored stage
- **THEN** the gate routes to the BankSelection step (the connect flow) — not the Dashboard

### Requirement: SPA ActivationGuide step
The SPA SHALL update the `ActivationGuide` step (shown after registration, before `BankSelection`) to explain that what follows is a **two-step process** where the user authorizes with their bank **twice**: (1) **Account linking** — connects Enable Banking / BankTeller to the user's financial institution in a new browser tab; (2) **Session authorization** — grants active session permissions in the current tab. Both are required to provide free access to their accounts. The screen SHALL show a primary "Start Bank Setup" button (label from the spec: "Start Bank Setup") that advances the onboarding state to `BankSelection`. The `ActivationGuide` step SHALL render inside the `WizardScaffold` (per `design-system-theme` shell requirement) with the flow-level frame grammar: headline at the top of the frame, error message (if any) below the headline, and the primary action as a full-width pill button at the bottom of the frame. The "Continue to your bank" action description from `AuthProgress` does not apply here. The screen content moves off `Card` containers entirely (per spec's shell screens migration requirement).

#### Scenario: Two-step explanation shown
- **WHEN** the `ActivationGuide` step is shown
- **THEN** it explains both steps (linking in a new tab, then session authorization in the current tab) and shows the "Start Bank Setup" button in the wizard frame

#### Scenario: Wizard frame present
- **WHEN** the `ActivationGuide` step is shown
- **THEN** it renders inside `WizardScaffold` with `WizardProgressIndicator` below the top bar and the primary action as a full-width pill button at the bottom of the frame

#### Scenario: User starts bank setup
- **WHEN** the user clicks "Start Bank Setup"
- **THEN** the onboarding state advances to `BankSelection`

### Requirement: Bank listing endpoint

The existing requirement is modified: the endpoint SHALL select its bank-list data source by application activity and SHALL filter, annotate, and strip the list for the sandbox environment as specified below; all other behavior (authenticated endpoint, no query parameters, `{name, country}` identification, `maximum_consent_validity` pass-through) is unchanged.

1. **Source selection**: when the EB application is active (per the application-status cache — sandbox applications are always active; production applications are active after the first account link), the endpoint SHALL fetch the list from the Enable Banking **data-plane** `GET /aspsps` (RS256 JWT — no refreshToken needed) via the `enable-banking-client` capability's `getAspsps()`. When the application is definitively inactive (`inactiveNeverLinked`, `inactiveButLinked`, or `deleted` — states in which the data-plane endpoint returns 403), the endpoint SHALL keep the existing control-plane source (refreshToken + fresh idToken). When the status lookup fails or the state is unknown, the endpoint SHALL attempt the data-plane source first and fall back to the control-plane source on a data-plane 403 — a 403 from `GET /aspsps` is a direct, authoritative active/inactive answer, so source selection self-heals instead of depending on the status cache (a stale `ACTIVE` cache entry after an app deletion at EB degrades to a 403 → control-plane fallback, not an error). The control-plane path's refreshToken-missing failure (500) applies only to the control-plane source. Rationale: the data-plane list is the same list `POST /api/auth` validates the selected bank against, so a bank shown to an active-app user always exists at auth initiation; the control-plane source remains only for the definitively-inactive production outlier — and it carries no sandbox credentials by design (its decoder tolerantly ignores unknown fields; with the 403 fallback in place, every credential-serving path is data-plane, so the decoder should not be "completed" later).

2. **Sandbox filtering**: when the registration environment is `SANDBOX` and the data-plane source was used, the endpoint SHALL filter the list server-side to sandbox-connectable banks: entries carrying a `sandbox` field OR matching a named-constant whitelist of documented working credential-less sandbox banks (currently Nordea and Mock ASPSP — banks documented by Enable Banking as working in sandbox without credentials but lacking the `sandbox` field; field absence is ambiguous — it cannot distinguish no-credentials-needed from disabled-or-unconfigured — so the whitelist is the explicit exception list, verified against the EB sandbox during implementation). Production lists remain unfiltered — the existing no-server-side-filtering contract holds for production; search/country/PSU-type filtering stays client-side in the SPA.

3. **Sandbox credentials pass-through**: each returned bank entry SHALL carry the parsed `sandbox` data (`users`: username, password, nullable otp per user) when present, so the SPA renders the credentials panel (per the sandbox credentials panel requirement) without a second fetch.

4. **Status fields suppressed in sandbox**: the availability status fields (`status`, `status_by_psu_type`) SHALL NOT be attached in the `SANDBOX` environment — the status data reflects production incidents and is meaningless (misleading) for sandbox testing. The status-attachment rules are unchanged for production.

5. **Deterministic ordering**: the endpoint SHALL return the list sorted by bank name, then country — regardless of the source's native order (the control-plane list happens to arrive sorted; the data-plane list arrives in arbitrary order). The ordering is a server-side contract so both sources present identically and the SPA needs no client-side sorting.

6. **Connected annotation**: each returned entry SHALL carry a `connected` flag (true when an `eb_sessions` row exists for the entry's `{name, country}`), computed from the local database — never from Enable Banking — so the SPA's bank selection can block already-authorized banks (per the SPA BankSelection step modification) without a second fetch. The flag is attached in both environments and from both sources.

#### Scenario: Active application gets the data-plane list
- **WHEN** `GET /api/aspsps` is called and the EB application is active (sandbox or production)
- **THEN** the list is fetched from the data-plane `GET /aspsps` (RS256 JWT) — the same source `POST /api/auth` validates against

#### Scenario: Inactive production keeps the control-plane list
- **WHEN** `GET /api/aspsps` is called and the EB application is definitively inactive (`inactiveNeverLinked`, `inactiveButLinked`, or `deleted`)
- **THEN** the list is fetched from the control-plane source (refreshToken + idToken) as before

#### Scenario: Status-lookup failure self-heals via the data-plane source
- **WHEN** `GET /api/aspsps` is called and the application-status lookup fails (or the cached state is stale) while the application is actually active
- **THEN** the list is served from the data-plane source; only a data-plane 403 falls back to the control-plane source — an active application (every sandbox app) keeps its bank list and credentials panel through a control-plane outage

#### Scenario: Sandbox list filtered to connectable banks
- **WHEN** `GET /api/aspsps` is called for a SANDBOX application
- **THEN** the returned list contains only banks carrying a `sandbox` field or matching the credential-less whitelist — a bank that cannot be connected in sandbox is never shown

#### Scenario: Production list remains unfiltered
- **WHEN** `GET /api/aspsps` is called for a PRODUCTION application
- **THEN** the full list is returned unfiltered, exactly as before this change

#### Scenario: Sandbox credentials passed through
- **WHEN** the list contains a bank with a `sandbox` field carrying users
- **THEN** the returned entry includes the sandbox users (username, password, nullable otp per user)

#### Scenario: Status fields suppressed in sandbox
- **WHEN** `GET /api/aspsps` is called for a SANDBOX application
- **THEN** no availability status fields are attached to any bank entry

#### Scenario: List ordering is deterministic
- **WHEN** `GET /api/aspsps` returns the bank list from either source
- **THEN** the entries are sorted by bank name, then country — the data-plane source's arbitrary native order never reaches the SPA

#### Scenario: Connected flag marks authorized banks
- **WHEN** `GET /api/aspsps` is called and the user holds an `eb_sessions` row for one of the returned banks
- **THEN** that bank's entry carries `connected: true` and no other entry does

### Requirement: Account linking endpoint

The existing requirement is modified: the endpoint SHALL continue to proxy to the Enable Banking control-plane `POST /api/link_accounts` with a fresh idToken and return `{ "authorization_url", "psu_id_hash" }`, but it SHALL NOT store the `psu_id_hash` or the selected bank info (`aspsp_name`, `aspsp_country`, `psu_type`) as onboarding-progress fields in the user session — the session carries identity only. Onboarding progress (selected bank, linking state) is derived server-side from the Enable Banking API and the `eb_sessions` / `accounts` tables (see the state endpoint requirement); the SPA passes the bank identifier explicitly to `POST /api/auth` on resume flows. The endpoint SHALL invalidate the shared whitelist cache AND the application-status cache on success (the first successful link flips the application state from `inactiveNeverLinked` to `inactiveButLinked` — a stale status cache would bounce a stageless cold boot back to ActivationGuide for up to its TTL) so subsequent `/api/onboarding/state` derivations observe the new link. On success the endpoint SHALL write the onboarding view position to the server-side session record (per the `onboarding-view-position` capability): stage `linking_progress` with the request's `aspsp_name`, `aspsp_country`, `psu_type` — this is view-position data (ephemeral flow control), not progress; on failure the previously stored view position SHALL be left untouched. Additionally, on success the endpoint SHALL parse the EB AIS sessionid from the returned `authorization_url` (the `sessionid` query parameter of the URL) and store it — together with the **poll base URL** (the `authorization_url`'s scheme + host, needed at poll time to construct the session-status request; the `authorization_url` itself is returned to the SPA and never stored server-side, so without a persisted base URL the cold-boot resume could not poll) — alongside the stage's bank triple in the view-position data (per the `onboarding-view-position` capability) so the linking-session-status poll endpoint can track the linking session server-side; the sessionid is a capability token handled per the `linking-session-polling` capability's privacy requirement. When the `authorization_url` carries no parseable `sessionid` parameter, the endpoint SHALL store the stage without a sessionid — the poll endpoint degrades to `unavailable` and the SPA falls back to the manual check screen; the linking flow itself is unaffected.

#### Scenario: Successful link request stores nothing in the cookie
- **WHEN** `POST /api/link-accounts` is called with valid parameters and a valid session
- **THEN** the endpoint refreshes the idToken, calls `linkAccounts`, returns `{ "authorization_url", "psu_id_hash" }`, writes NO progress fields, and invalidates the whitelist cache and the application-status cache

#### Scenario: Successful link request writes the view position
- **WHEN** `POST /api/link-accounts` succeeds
- **THEN** the server-side session record stores stage `linking_progress` with the request's bank triple, overwriting any previously stored stage

#### Scenario: Successful link request stores the EB AIS sessionid and poll base URL
- **WHEN** `POST /api/link-accounts` succeeds and the returned `authorization_url` contains a `sessionid` query parameter
- **THEN** the endpoint parses the sessionid from the URL and stores it together with the URL's scheme + host (the poll base URL) with the `linking_progress` stage's bank triple in the view-position data, overwriting any previously stored sessionid and base URL

#### Scenario: Authorization URL without a sessionid does not fail the link
- **WHEN** `POST /api/link-accounts` succeeds but the returned `authorization_url` carries no parseable `sessionid` parameter
- **THEN** the endpoint stores the `linking_progress` stage without a sessionid and still returns `{ "authorization_url", "psu_id_hash" }` — the SPA later degrades to the manual check screen via the poll endpoint's `unavailable` state

#### Scenario: Failed link request leaves the view position untouched
- **WHEN** `POST /api/link-accounts` fails (control-plane error)
- **THEN** any previously stored view position is left untouched

### Requirement: Auth initiation endpoint

The existing requirement is modified: in addition to its current behavior, the endpoint SHALL stage the selected ASPSP's logo URL and BIC in the `bank_auth` flow record's payload alongside the `authorization_id` (the ASPSP list is already fetched fresh per request to look up `maximum_consent_validity`; the logo URL and BIC are taken from the same list entry — no additional Enable Banking call; the BIC is staged here for the same reason as the logo: the authorize response cannot supply it — Enable Banking's authorize-result ASPSP schema is minimal). The staged values are ephemeral flow data consumed by the auth callback's merge (per the session-independent auth-callback requirement); they are overwritten on every new `POST /api/auth` call (a new flow record is created and the owner's unconsumed `bank_auth` outcomes are discarded) and are not an onboarding view position. The endpoint's onboarding view-position write (the `auth_progress` stage, to the server-side session record) is unchanged and applies to every call, including add-flow calls — no mode distinction exists (see the add-bank entry point requirement for why none is needed).

#### Scenario: Logo staged at auth initiation
- **WHEN** `POST /api/auth` succeeds for a selected bank
- **THEN** the `bank_auth` flow record's payload stages that ASPSP's logo URL and BIC (from the already-fetched ASPSP list) for consumption by the auth callback

### Requirement: Link-completion check endpoint
`GET /api/onboarding/link-status` SHALL answer purely from the control-plane whitelist lookup, not from cookie state. Because the user just clicked "I've completed linking", the endpoint SHALL bypass/invalidate the shared ≤ 60 s whitelist cache and fetch fresh; on a fresh fetch that finds a match, it SHALL prime the cache with the fresh result so downstream `/api/onboarding/state` calls stay consistent. It SHALL NOT require a `psuIdHash` in the session. When the caller (SPA) is waiting for a specific bank, matching by aspsp name/country remains supported. Being user-triggered (one click per completion), this per-click cache bypass is acceptable load — the no-hammering guarantee applies to the polled `/api/onboarding/state` path only.

#### Scenario: Link completed
- **WHEN** the linked bank appears in `whitelisted_accounts`
- **THEN** the endpoint reports completion, optionally narrowed to the selected bank's aspsp name/country

#### Scenario: Link not yet completed
- **WHEN** no matching whitelist entry exists yet
- **THEN** the endpoint reports pending, without consulting cookie state

#### Scenario: Session required
- **WHEN** called without a valid session cookie
- **THEN** it returns 401

### Requirement: Cancel-linking endpoint

The system SHALL expose an authenticated `POST /api/onboarding/cancel-linking` endpoint. Because onboarding progress no longer lives in the session, the endpoint SHALL have no session linking-fields to clear; it SHALL discard the owner's unconsumed `bank_auth` flow-record outcomes (a pending failure outcome refers to the abandoned attempt — see the session-independent auth-callback requirement's supersede semantics), SHALL write the onboarding view position stage `bank_selection` with the bank triple cleared (per the `onboarding-view-position` capability — the user deliberately returned to the bank list, and a refresh there must restore the bank list, not bounce elsewhere), and SHALL return `{ "success": true }`. The endpoint SHALL require a valid BankTeller session. SPA-side navigation back to BankSelection SHALL always be allowed, even mid-linking — `selected_bank` is a resume aid, never a navigation lock. The SPA fires this touchpoint fire-and-forget from two further UI actions that record the same deliberate-full-list decision: the ActivationGuide "start bank setup" button and the resume-card dismissal (`dismissResumeCard`) — so the stored `bank_selection` stage suppresses the resume card on a subsequent refresh (the card's display condition is `selected_bank` present AND no stored `bank_selection` stage).

#### Scenario: Cancel remains a no-throw flow reset
- **WHEN** `POST /api/onboarding/cancel-linking` is called with a valid session
- **THEN** the endpoint discards the owner's unconsumed `bank_auth` outcomes, writes stage `bank_selection` (bank triple cleared), and returns `{ "success": true }`, regardless of current linking state

#### Scenario: Refresh after cancel returns to the bank list
- **WHEN** the user cancels linking and refreshes the page within the same session
- **THEN** the SPA restores the bank-list step as the plain full list — the resume card is suppressed (the stored `bank_selection` stage records the deliberate full-list decision), even though `selected_bank` is still present — not ActivationGuide, not the linking page, and not the resume card

#### Scenario: Return to bank selection is always allowed
- **WHEN** the user is mid-linking (e.g. on the Linking or Authorization step) and navigates back to BankSelection
- **THEN** the SPA allows the navigation and the server does not block it (no navigation lock)

#### Scenario: Session required
- **WHEN** the endpoint is called without a valid session
- **THEN** it returns 401

### Requirement: Onboarding state endpoint

The existing requirement is modified: the endpoint SHALL extend the `auth_failed` derivation and SHALL add two response fields:

- `onboarding_flow_state` (string|null): the state token of the owner's live `email_link` flow record when the resumable-flow rung's guards hold (per the `onboarding-view-position` capability's server-resolved onboarding route requirement — a live record AND credentials not yet persisted); null otherwise. Exposed so a reloaded SPA can complete the registration against the record (the same trust level as the start endpoint's response and the email link's continueUrl).
- `environment` (string|null): the registration environment parsed from the control-plane application entry (per the `eb-application-status` capability) — `SANDBOX` / `PRODUCTION`, null when the lookup failed or the entry carries no recognizable value. Re-exported so the SPA can branch the connect flow without client-side routing logic: the SPA uses it to skip the account-linking step for sandbox (linking is a production-only entitlement — sandbox access is free without it).
- `auth_failed` (routing flag): the derivation is extended — true iff `auth_error` is non-null AND `auth_completed` is false AND (`linking_completed` is true OR `environment` is `SANDBOX`). For sandbox applications the whitelist is always empty (linking is not part of sandbox onboarding), so the `linking_completed` condition alone would never surface a sandbox authorization failure.

All other derivations and behaviors of the requirement (caching, degradation, 401) are unchanged.

#### Scenario: Environment reported for connect-flow branching
- **WHEN** `GET /api/onboarding/state` is called and the control-plane lookup succeeds
- **THEN** the response carries `environment` (`SANDBOX` or `PRODUCTION`), and the SPA's BankSelection step uses it to skip the linking step for sandbox selections

#### Scenario: Sandbox authorization failure surfaces
- **WHEN** a sandbox user (environment `SANDBOX`, empty whitelist, no `eb_sessions` row) has an `auth_error` recorded from a failed authorization callback
- **THEN** `auth_failed` is true and the SPA routes to the AuthProgress failure display with retry — the failure is never silently dropped

#### Scenario: Flow-state token reported for a resumable registration
- **WHEN** `GET /api/onboarding/state` is called while the owner has a live `email_link` flow record and the registration has not persisted its credentials
- **THEN** the response carries `onboarding_flow_state` with the record's state token, and the SPA completes the registration against the record

#### Scenario: Flow-state token absent outside the resumable window
- **WHEN** `GET /api/onboarding/state` is called with no live `email_link` record, or the registration has already persisted its credentials
- **THEN** the response carries `onboarding_flow_state: null`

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

### Requirement: Consent Preview Info Box (Tier 4)
The `AuthProgress` consent preview SHALL render inside the `DecisionBox` component (per design D15). The `DecisionBox` SHALL accept an optional trailing accessory content slot (`{ total() }`); `AuthProgress` places the secondary "Back to bank selection" pill button followed by a one-line "same-tab redirect" warning inside this slot. The info box SHALL be placed so it conforms to DESIGN-LANGUAGE §7 (outcome box position).

#### Scenario: AuthProgress consent preview is a DecisionBox
- **WHEN** the user reaches `AuthProgress`
- **THEN** the consent-preview box is rendered with the design system `DecisionBox`, with the close-out watch-outs box replacing the previous separate `Card`-based info layout (OutcomeBox is removed; all usages migrated to `DecisionBox`)

#### Scenario: DecisionBox trailing slot
- **WHEN** the consumer supplies trailing accessory content
- **THEN** the `DecisionBox` places it to the right of the item row on wide layouts (per D15), vertically stacked with the item row on the Form width

### Requirement: Linking Open/Re-open Flow
The existing requirement is modified: the `LinkingProgress` step SHALL treat opening the Enable Banking linking page and re-opening it as a single affordance inside `WizardScaffold`. Content SHALL explain that linking happens in **a new tab** (Tier 2 explanation). In the **fresh-link entry** (the step entered directly after a successful `POST /api/link-accounts`, linking tab not yet opened), the step SHALL show an "Open linking page" primary button — a direct user gesture, the only popup-blocker-safe way to open the tab; once the tab has been opened (or on resume/re-open entry), the affordance becomes the waiting layout's subdued "Re-open linking page" quiet action (per the SPA LinkingProgress step requirement's waiting state), available in the `waiting`, `confirming`, `unconfirmed`, and `unavailable` poll states so the user can recover from accidentally closing the linking tab — the `cancelled` and `failed` failure panels carry only the "Try linking again" action (the accidental-close info-box copy is incongruous on a failure panel and would duplicate the retry's effect). The fresh-entry "Open linking page" primary button SHALL be placed in the wizard footer's primary forward slot — it is the step's main action, and the wizard pattern places every step's main action there (body placement made the single most critical action read as optional); it is a standard forward `ActionButton` exactly matching the other steps' forward buttons (no special styling, no external-link icon), and the footer click is a direct user gesture, so opening the tab via `window.open` remains popup-blocker-safe. The forward slot is a function of the poll state and the tab-opened flag: in the `waiting` state it carries "Open linking page" while the linking tab has not yet been opened and is empty once it has (the manual check is hidden while polling is healthy); the "I've completed linking, authorize now" manual check action occupies it in the `unconfirmed` state and in the `unavailable` state once the tab has been opened (completion is not yet possible before the tab is opened); in the `cancelled` and `failed` states it carries the "Try linking again" action. The wizard one-liner SHALL switch with the tab-opened flag and the poll state (fresh entry: the redirect explanation ending "click below to open the connection page in a new window"; tab opened with polling active — `waiting`, `confirming`, `done`: "Complete the connection in the Enable Banking window. This page will advance automatically once confirmed.") so the forward button's disappearance is explained by the visible content change rather than reading as a glitch. In the poll states where polling has STOPPED, the one-liner SHALL NOT promise automatic advancement (it would be false — the SPA no longer polls): `unconfirmed` gets copy pointing at the manual check, `unavailable` gets the resume one-liner ("Account linking was started in a previous session. If you've completed linking in the Enable Banking control panel, click below to continue to authorization." per design D9(6)), and `cancelled`/`failed` get copy deferring to the failure panel in the body. The flow-level error banner on this step SHALL be restricted to **linking-flow errors** (the `link-status` check failing or reporting not-linked, and linking-page errors) — authorization failures (`auth_error`) no longer surface here: they route to the AuthProgress step per the `auth_failed` flag (see the SPA AuthProgress step requirement), and the raw `auth_error` value SHALL NOT be rendered.

#### Scenario: Open vs Re-open linking tab
- **WHEN** the user is on `LinkingProgress`
- **THEN** the step shows an "Open linking page" primary button in the wizard footer's forward slot if the linking tab has never been opened in this flow, and the subdued "Re-open linking page" quiet action (in the waiting layout's info box) if the tab was previously opened (e.g. resume after an error, a refresh, or in a new browser tab)

#### Scenario: Forward slot placement is state- and tab-opened-dependent
- **WHEN** the LinkingProgress step renders in a given poll state
- **THEN** the wizard footer's primary forward slot carries: "Open linking page" in the `waiting` and `unavailable` states while the linking tab has not yet been opened; nothing in the `waiting` state once the tab has been opened; "I've completed linking" in the `unconfirmed` state and in the `unavailable` state once the tab has been opened; and "Try linking again" in the `cancelled` and `failed` states

#### Scenario: Flow-level error banner placement
- **WHEN** a linking-flow error message is present on `LinkingProgress`
- **THEN** it renders at the top of the `WizardScaffold` frame, below the headline and above the explanatory body text, using the design-system `DecisionBox` banner pattern — authorization failures never render here (they route to AuthProgress)

### Requirement: Sandbox onboarding completion

The system SHALL treat account authorization as required for onboarding completion regardless of the registration environment: a sandbox application auto-activates on registration, but onboarding is not complete until at least one `eb_sessions` row exists. Consequences: (1) the route resolver's sandbox auto-activation rung is removed — a session-less sandbox user routes to `bank_selection` (the connect flow entry) via the whitelist rungs (per the `onboarding-view-position` capability's server-resolved onboarding route modification); (2) the SPA continues the connect flow after sandbox registration (per the onboarding completion endpoint modification); (3) the connect flow for sandbox skips account linking (per the SPA BankSelection step modification); (4) sandbox authorization failures and mid-authorization reloads surface through the extended `auth_failed` derivation and stage honoring. Rationale: the account overview is the product — a user without an authorized session has no usable dashboard; and requiring authorization uniformly deletes the session-less user class, collapsing the class-dependent reload and failure machinery the add-bank flow would otherwise need. **Precision note (D18)**: the completion condition is UNCHANGED — "at least one `eb_sessions` row" remains what completes onboarding, exactly as this requirement's non-goal states. The resolver's dashboard RUNG keys on the ever-onboarded marker instead (per the `onboarding-view-position` capability's server-resolved onboarding route modification: set at first authorization, cleared only by the re-registration purge) — so removing the last connection routes an ever-onboarded user to the dashboard's standing empty state rather than regressing to the wizard. Completion and routing are distinct concerns: the marker records that onboarding was ever completed; it never re-completes or un-completes it.

#### Scenario: Session-less sandbox user routes to the connect flow
- **WHEN** a sandbox application is active and the user has no `eb_sessions` row (fresh sandbox onboarding, or a reload before the first authorization)
- **THEN** the resolved route is `bank_selection` — not `dashboard`

#### Scenario: Sandbox onboarding completes on first authorization
- **WHEN** a sandbox user completes the connect flow (bank selection → authorization → callback) and the first `eb_sessions` row persists
- **THEN** the resolver routes to `dashboard` through the ever-onboarded marker rung (set in the same transaction) — production and sandbox onboarding complete identically

#### Scenario: Completion survives remove-all
- **WHEN** an ever-onboarded user removes their last connection (zero `eb_sessions` rows, marker set)
- **THEN** onboarding remains completed — the user routes to the dashboard's standing empty state; the completion condition's "at least one row" applies at completion time, and the marker carries the completed state forward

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

### Requirement: Add-bank entry point

The Settings screen's bank connections section SHALL offer the canonical "+ Connect bank" action (per the `bank-connection-management` capability's connect bank action requirement) that starts a connect flow for an additional bank through the existing wizard, entered at bank selection; the dashboard's zero-account empty state keeps a direct "Connect a bank" trigger (a first-run call-to-action is not bank management — a brand-new user connects their first bank from the dashboard). The add-flow connects banks, not accounts: one bank holds exactly one authorization, and the flow's bank selection blocks already-connected banks (per the SPA BankSelection step modification) — extending or narrowing a connected bank's account set is a re-authorization of that bank, a refresh of its EB session (the same process regardless of why the refresh is needed; the consent-dead and expired notices remain as additional triggers, and the affordance to refresh any bank's authorization — regardless of consent state — is provided by the `bank-connection-management` capability's per-bank refresh action; the notices are never the exclusive path), never a second add-flow authorization. The add-flow SHALL be client-side state only: the SPA navigates to the wizard directly; no server-side mode exists, and none is needed — every authenticated user has completed onboarding (the ever-onboarded marker is set — per the `database` capability's ever-onboarded marker requirement, set at first authorization and surviving connection removal), so the resolver's stage branch is never consumable, and any view position the flow's touchpoints persist (the `auth_progress` stage from `POST /api/auth`, the `linking_progress` stage from `POST /api/link-accounts`, a `bank_selection` stage from cancel-linking) is a dead letter. A page reload at any point in the add-flow SHALL therefore abandon it — the resolver returns `dashboard` via the ever-onboarded marker rung (per the `onboarding-view-position` capability's server-resolved onboarding route modification) and the user lands on the account overview, uniformly, with no class-dependent boundary. The wizard's exit affordance in add-mode SHALL abandon the flow and return to the dashboard; it MAY reuse the existing cancel-linking machinery (its `bank_selection` stage write is a dead letter, and it clears any stale one-shot `authError` — a beneficial cleanup, not a hazard).

The return via the callback URL is not an abandonment: the callback route is public and mode-agnostic — it processes the authorization result identically for onboarding and add-flows (no mode parameter exists on the URL, and none is needed), and the post-callback cold boot derives its routing entirely from server-side state: the resolver's route (`dashboard`, via the `eb_sessions` rung) plus the one-shot signals (`pendingInitialImport` → import step → dashboard on success; `authError` → dashboard notice on failure). The add-flow's client-side state ends at the Enable Banking redirect by design; everything after the callback is the shared, mode-agnostic continuation.

An auth failure during an add-flow or a re-authorization SHALL surface as a dashboard notice (the design system's `DecisionBox` pattern) with kind-based failure copy — the SPA selects its message variant from `auth_error_kind` alone; the raw `auth_error` string is diagnostics-only and never rendered. The notice's trigger is the presentation signal, not the routing flag: `authError`/`authErrorKind` non-null while the resolver routes to the dashboard — the `auth_failed` routing flag is definitionally false for every dashboard user (the ever-onboarded marker rung holds the route and the rung's ever-onboarded guard prevents the flag from firing for a user who completed onboarding) and MUST NOT gate the notice (an implementation keying on it produces dead code in every scenario, silently swallowing the failure). The notice's retry affordance SHALL re-enter the flow the user was in: an add-flow failure re-enters at bank selection (a fresh selection — the retry never re-initiates `POST /api/auth` directly with stale state); a re-authorization failure re-enters the direct re-authorization path at the auth-progress step with the same bank pre-selected (bank selection would block the connected bank). The notice's dismissal or retry SHALL consume and clear the one-shot `authError`/`authErrorKind` signals (e.g. via the existing cancel-linking touchpoint, which clears them and whose stage write is a dead letter), so the notice does not recur on subsequent cold boots.

Mode separation: the add-flow SHALL reuse the wizard's connect steps (bank selection, linking progress, auth progress, import step) while keeping the two flows cleanly separated: (a) the add-flow enters at bank selection and SHALL NOT render onboarding-only steps (email entry, waiting for authentication, registration review, verifying, activation guide); (b) the wizard's exit affordance in add-mode SHALL abandon the flow and return to the dashboard — never onboarding abort/reroute semantics; (c) the add-flow SHALL NOT activate the wizard's resume-mode machinery (resume card, stage-bank restoration): it is always a fresh bank selection — while the BankSelection step's server-derived `linked_banks` selection-routing remains active and mode-independent (selecting a linked-but-not-yet-authorized bank skips linking progress; already-connected banks are blocked entirely per the SPA BankSelection step modification — same-bank re-authorization is not an add-flow operation); (d) the reverse direction is structural: the connect-bank actions exist only on authenticated surfaces (the Settings bank connections section and the dashboard's empty state), which the resolver gates behind the ever-onboarded marker (uniformly — production and sandbox alike, per the sandbox onboarding completion requirement and its D18 precision note), so a user in onboarding cannot enter an add-flow — and add-mode state is client-side only, so it cannot survive a cold boot or contaminate a resolver decision.

#### Scenario: Add-bank starts the connect flow
- **WHEN** a fully onboarded user activates "+ Connect bank" in the Settings bank connections section (or the dashboard empty state's "Connect a bank" trigger)
- **THEN** the wizard opens at bank selection in add-mode — client-side state only, with no server-side mode

#### Scenario: Reload abandons the add-flow
- **WHEN** the user reloads mid add-flow (bank selection, linking progress, redirect, or import step)
- **THEN** the SPA routes per the normal resolver (dashboard); the flow is abandoned, not resumed — any persisted stage is a dead letter

#### Scenario: Additional bank merges alongside existing banks
- **WHEN** the add-flow authorizes a bank that is not yet connected
- **THEN** the callback's merge persists the new session and its accounts alongside the existing banks, and the import step runs for the new session's accounts

#### Scenario: Already-connected bank cannot be re-added
- **WHEN** the add-flow's bank selection shows a bank the user already authorized
- **THEN** the entry is disabled with the already-connected explanation; a second authorization for that bank cannot be started through the add-flow (extending its account set is a refresh of the bank's authorization — not an add-flow operation)

#### Scenario: Add-flow auth failure surfaces on the dashboard
- **WHEN** an add-flow authorization fails and the SPA cold-boots after the callback
- **THEN** the dashboard shows the auth failure as a notice with kind-based copy and a retry affordance (which re-enters the add-flow at bank selection), not a wizard screen — the notice keys on `authError` being non-null while routed to the dashboard, never on the `auth_failed` routing flag; dismissal or retry clears the one-shot `authError`/`authErrorKind` signals so the notice does not recur on cold boots

#### Scenario: Re-authorization failure surfaces on the dashboard
- **WHEN** a re-authorization fails and the SPA cold-boots after the callback
- **THEN** the dashboard shows the auth failure notice with a retry affordance that re-enters the direct re-authorization path at the auth-progress step with the same bank pre-selected — never bank selection, which blocks the connected bank

#### Scenario: Onboarding-only steps are unreachable in add-mode
- **WHEN** the add-flow renders the wizard
- **THEN** only the connect steps are reachable; email entry, waiting for authentication, registration review, verifying, and activation guide never render, regardless of state transitions

#### Scenario: Wizard exit in add-mode abandons to the dashboard
- **WHEN** the user uses the wizard's exit affordance during an add-flow
- **THEN** the SPA abandons the flow and returns to the dashboard — no onboarding abort/reroute semantics apply

#### Scenario: Resume mode never activates in add-mode
- **WHEN** the add-flow enters bank selection while sessions and linked banks already exist
- **THEN** the wizard runs a fresh bank selection without resume-mode machinery (no resume card, no stage-bank restoration), while the server-derived `linked_banks` selection-routing remains active for linked-but-not-yet-authorized banks (selecting one skips linking progress); already-connected banks are blocked — disabled with the already-connected explanation, never routed directly to auth progress

#### Scenario: Callback return continues the add-flow mode-agnostically
- **WHEN** the user returns from the bank's authorization page via the callback URL after starting an add-flow
- **THEN** the callback processes the result identically to an onboarding authorization (no mode parameter on the URL), and the post-callback cold boot routes entirely from server-side state: on success the import step runs for the newly authorized session (confined in the dashboard's content zone with the bar visible) before the dashboard; on failure the dashboard shows the auth-failure notice

### Requirement: Wizard flow context

The wizard chrome (eyebrow, progress indicator, title, one-liner) SHALL reflect the active flow, never a hard-coded maximum: the same wizard steps are reused by flows of different lengths and purposes, and the chrome is the only place the user learns what they are doing — the steps themselves feel identical across flows. The SPA SHALL derive the flow context from client-side state it already holds: (1) **re-authorization** — entered from the consent-dead notice with the bank pre-selected (per the `account-overview` capability's consent health requirement); (2) **add-bank** — the client-side add-mode flag (per the add-bank entry point requirement); (3) **initial setup** — everything else (resolver-driven onboarding), split by the registration environment into production and sandbox variants.

**Step sets** — the progress indicator and step counts SHALL use the active flow's canonical step set, not the global step enum: initial setup (production) 8 steps (email → waiting → registration review → verifying → activation guide → bank selection → linking progress → auth progress); initial setup (sandbox) 6 steps (no activation guide, no linking — per the sandbox onboarding completion requirement); add-bank (production) 3 steps (bank selection → linking progress → auth progress); add-bank (sandbox) 2 steps (bank selection → auth progress); re-authorization 1 step (auth progress). The position SHALL be the index of the current step within the active flow's set; a routing skip within a flow (e.g. the `linked_banks` selection-routing skipping linking progress) advances the position without changing the set — the bar shows the flow's shape, not the visitation history. The initial-import step is signal-driven and renders as a dashboard overlay; it is never counted. When the registration environment is unknown (`null` — control-plane lookup failure), the SPA SHALL derive the production step sets (8 for initial setup, 3 for add-bank) — consistent with the never-guess-sandbox rule.

**Eyebrow** — the brass eyebrow SHALL carry the flow identity and, for multi-step flows, the step position in the compound format `[FLOW IDENTITY] · STEP N OF M`: `INITIAL SETUP · STEP N OF 8` (production) / `INITIAL SETUP · STEP N OF 6` (sandbox), `ADD A BANK · STEP N OF 3` (production) / `ADD A BANK · STEP N OF 2` (sandbox). For the single-step re-authorization flow the eyebrow SHALL carry the flow identity alone — `RE-AUTHORIZATION` — and SHALL NEVER render a step count: `STEP 1 OF 1` is an anti-pattern (a single-step action is a discrete confirmation, not a sequence; a "1 of 1" label induces hesitation about what comes after). "Initial setup" is used over "onboarding" — plain English for the first-run framing.

**Progress indicator** — the `WizardProgressIndicator` SHALL render the active flow's step count (`totalSteps` = the flow set's size, `currentStep` = the position within it). For the single-step re-authorization flow the indicator SHALL be omitted entirely (`progress = null`): a single node communicates zero progression and adds false visual weight. The indicator's mono step label SHALL be omitted in wizard chrome (per the `design-system-theme` capability's WizardProgressIndicator modification) — the compound eyebrow is the single source of the step count, never rendered twice within the same header block.

**Titles and one-liners** — the step-descriptive titles ("Choose your bank", "Linking your account", "Authorizing session") SHALL be kept for the initial-setup and add-bank flows (the eyebrow carries the flow context; the titles stay stable). The re-authorization flow SHALL adapt the AuthProgress title to name the bank: "Re-authorize <Bank Name>" (fallback "Re-authorize your bank" when the name is unavailable) — the user entered from a consent-dead notice and never chose from a list, so the title is where the institution is named. The AuthProgress one-liner SHALL distinguish the flow's objective: "You'll be redirected to your bank's secure page to grant account access. Here's what to expect:" for initial setup and add-bank, versus "You'll be redirected to your bank's secure page to renew account access. Here's what to expect:" for re-authorization — "renew" reinforces that an existing link is being refreshed, not a new connection initiated.

#### Scenario: Add-bank chrome reflects the shorter flow
- **WHEN** a fully onboarded user starts the add-bank flow and the wizard opens at bank selection
- **THEN** the eyebrow reads "ADD A BANK · STEP 1 OF 3" (sandbox: "ADD A BANK · STEP 1 OF 2") and the progress indicator renders the flow's node count — never "STEP 6 OF 8" or an 8-node bar

#### Scenario: Sandbox onboarding counts its own steps
- **WHEN** a sandbox user advances through initial setup
- **THEN** the eyebrow counts against 6 steps and the indicator renders 6 nodes — the skipped activation guide and linking steps are not counted

#### Scenario: Re-authorization shows no step count and names the bank
- **WHEN** the consent-dead notice's re-authorization action enters the wizard at the auth-progress step
- **THEN** the eyebrow reads "RE-AUTHORIZATION" with no step count, no progress indicator renders, and the title reads "Re-authorize <Bank Name>" with the renew one-liner

#### Scenario: Production onboarding chrome is unchanged in shape
- **WHEN** a production user advances through initial setup
- **THEN** the eyebrow reads "INITIAL SETUP · STEP N OF 8" and the indicator renders 8 nodes — the flow's full sequence, prefixed with the flow identity

### Requirement: Sandbox credentials panel

In the sandbox environment, the wizard's AuthProgress step SHALL render a sandbox credentials panel for the selected bank when the bank's list entry carries sandbox users: a Tier 4 Info Box (per DESIGN-LANGUAGE §4 — OutlinedCard, surfaceContainer background, 1dp hairline outline, medium corner radius) with the eyebrow `SANDBOX TEST CREDENTIALS` (brass, uppercase, labelSmall), the one-liner "Use these test credentials at the bank's login page." (bodySmall, onSurfaceVariant), and one key-value ledger row per credential field — Username, Password, and, when the selected user carries an OTP, One-time code with the helper "Enter when prompted for two-factor authentication." Values SHALL render in cleartext mono figures (public test dummies — masking adds no security) with a per-field copy button in the inline icon-action tier (DESIGN-LANGUAGE §6.1.1: 24×24dp footprint, 14dp copy icon, `shapes.small` bounded ripple, opt-out of the 48dp minimum interactive size via `LocalMinimumInteractiveComponentSize provides Dp.Unspecified` — the button never inflates the row beyond its natural text height; emerald check confirmation for ~1.5s, tooltip "Copied", both preserved at the smaller size); no copy-all action exists (bank portals have separate input fields). When the bank carries multiple sandbox users, a FilterChip row ("User 1", "User 2", …) SHALL switch the displayed user's values in place (default: the first user). The panel SHALL render only on the AuthProgress step (above the consent explainer) — the single point where credentials are consumed: the step's forward action redirects to the bank's login page, so an earlier placement would only shuffle layout while the user browses banks (banks differ in credential scheme — user count, OTP row, credential-less variant) — and SHALL persist across auth retries (alongside the failure panel). The panel footer SHALL carry the auto-open note (per the sandbox credentials popup route requirement) and, after a hairline divider, the link "View Enable Banking sandbox documentation ↗" (labelSmall, primary, 14dp OpenInNew icon, opens in a new tab). The documentation link and the "Pop out" affordance SHALL use the extra-small inline text-button treatment (DESIGN-LANGUAGE §6.1.1): 28dp container height, `labelSmall` typography, 14dp icon, `shapes.small`, trimmed content padding (8dp horizontal, 2dp vertical — the documentation link uses 0dp start padding so it aligns flush with the credential rows above the divider), and opt-out of the 48×48dp minimum interactive component size (`LocalMinimumInteractiveComponentSize provides Dp.Unspecified` — the visual bounds are the touch target). These two auxiliary affordances are exempt from the 44×44dp mobile touch-target rule; the copy buttons share the exemption — the 24×24dp footprint applies on desktop and mobile alike (WCAG 2.5.8: the trailing placement and row spacing separate the targets, and a 44dp box beside a single-line mono value would destroy the ledger density).

For whitelisted credential-less sandbox banks (per the bank listing endpoint's filter — banks that work in sandbox without credentials), the panel SHALL render the same box with the eyebrow `SANDBOX ACCESS` and the copy "This bank does not require test credentials. Follow the prompts on the bank's sandbox page to approve access." plus the same documentation link — the user never wonders whether the panel failed to load. A bank carrying a `sandbox` field with an EMPTY users list SHALL render this same credential-less variant (the filter keeps it — the field is present — but there are no credentials to show; the variant closes the only hole in the never-a-seemingly-broken-panel invariant). The credential-less variant suppresses the auto-open note and the "Pop out" affordance (per the sandbox credentials popup route requirement) — there are no credentials to keep visible across the redirect.

The sandbox bank list SHALL present itself honestly: a quiet orientation line above the search reads "Showing N banks available for sandbox testing." (live count from the loaded list, never hard-coded; "Found N matching sandbox banks." while searching), the search-first interaction is retained, and no grouping is introduced (the sandbox list SHALL NOT diverge structurally from the production list). At mobile widths (<480dp) each credential row stacks its label above the value + copy affordance at 44×44dp touch targets.

#### Scenario: Panel renders for a bank with credentials
- **WHEN** a sandbox user advances to the AuthProgress step for a bank whose list entry carries sandbox users
- **THEN** the credentials panel renders above the consent explainer, with one cleartext mono row per field and a per-field copy button

#### Scenario: Multiple sandbox users switch in place
- **WHEN** the selected bank carries more than one sandbox user
- **THEN** a FilterChip row switches the displayed user's credential values in place, defaulting to the first user

#### Scenario: OTP field renders when present
- **WHEN** the selected sandbox user carries an OTP value
- **THEN** the panel renders the One-time code row with its two-factor helper text

#### Scenario: Credential-less bank gets the access variant
- **WHEN** a sandbox user advances to the AuthProgress step for a whitelisted credential-less bank (no sandbox users)
- **THEN** the panel renders the `SANDBOX ACCESS` variant with the no-credentials copy and the documentation link — never an absent or seemingly-broken panel

#### Scenario: Panel persists across an auth retry
- **WHEN** an authorization attempt fails and the AuthProgress failure panel renders
- **THEN** the credentials panel remains visible alongside it

### Requirement: Sandbox credentials popup route

The SPA SHALL register a public route `/sandbox-credentials` (per the `spa-shell` capability's public-routes modification) that renders the credentials panel in a standalone browser window, so the credentials stay visible while the main tab is redirected to the bank's authorization page. The route reads the bank identity from URL query parameters (`name`, `country` — the URL carries bank identity ONLY, never credentials; the opener SHALL construct it with proper URL encoding (`URLSearchParams`/`encodeURIComponent` — bank names contain spaces and ampersands), and the route SHALL treat whitespace-only parameter values as malformed), fetches the bank list via the session-cookie-authenticated `GET /api/aspsps`, resolves the bank by exact `{name, country}` match, and renders the same panel component as the wizard (pixel-identical, theme included via shared localStorage) — with one deliberate deviation: the "Pop out" affordance SHALL be hidden in the popup (the panel is already popped out; the button would only refresh the popup itself — a no-op affordance is worse than a small asymmetry). The popup uses the Public Screen Family treatment (per DESIGN-LANGUAGE §6.5): `ScreenShell` at reduced max width (~420dp), a compact brand lockup (mark + wordmark + quiet brass `SANDBOX` chip), no theme toggle, no logout, no wizard chrome; a bank identity header (bank name; country + BIC subline, BIC in mono) confirms which institution the window belongs to; the documentation link appears in the popup footer. The window targets ~460×580 (resizable; on mobile the route degrades to a regular tab — the layout is responsive). The window title SHALL read "BankTeller — Sandbox Credentials: <Bank Name>" once the bank resolves; the loading and error states show the generic title without the bank name.

Auto-open: in the sandbox environment, the AuthProgress step's "Continue to your bank" action SHALL open the popup **first, synchronously within the click handler** (a user gesture, so popup blockers generally allow it) using a deterministic window name (`bankteller_sandbox_credentials` — a re-click re-focuses the existing window instead of spawning duplicates) — the popup URL carries only the already-known bank identity (`name`/`country`), so no auth response is needed to open it. Only after the popup is opened SHALL the handler initiate the fresh `POST /api/auth` and redirect the main tab to the response URL — an implementation that awaits the auth call before `window.open` consumes the user activation and the popup blocker suppresses the window, the exact failure the synchronous-first ordering prevents. **Credential-less banks skip the auto-open entirely**: the SPA already knows from the bank-list data whether the selected bank carries sandbox users (it renders the `SANDBOX ACCESS` panel variant for exactly these banks), so the Continue handler evaluates the condition per click — no popup, no note, no "Pop out" affordance for a bank whose authorization page needs nothing typed; the handler proceeds directly to the auth request and redirect. The panel carries the quiet note "Credentials will open in a separate window when you continue." (footer, above the documentation divider — credential-carrying banks only). A "Pop out" affordance (OpenInNew icon, label "Pop out", tooltip "Keep credentials visible in a floating window during bank login") sits at the panel header's top-right — the manual path and the recovery path when a popup blocker suppressed the auto-open — but SHALL NOT render in the popup itself (the panel is already popped out; the button would only refresh the popup) nor on the credential-less variant (its popup content would repeat the panel — a no-op affordance is worse than a small asymmetry).

Auto-close: the popup's lifetime ends at the flow's terminal points — the callback return and the dashboard entry. The callback route (`/enable-banking-callback`) SHALL, on load, attempt to close the popup regardless of the callback's outcome (success, error, or out-of-band code entry — the popup's job ended when the user left the bank's login page). Dashboard entry SHALL likewise attempt the close: it covers the cancel path — the auth-progress back affordance's abandon action (cancel-linking) answers with a server-side 302 to the dashboard, so the close fires on arrival — and every other route that lands the user on the dashboard while a popup lingers (the auth-failure notice, the import step after a successful callback). The within-flow back at the auth-progress step (initial setup) deliberately does NOT close the popup: the user remains inside the authorization flow and may continue again momentarily; the popup refreshes with the selected bank's credentials on the next Continue (the deterministic window name re-grasps or re-spawns).

The close mechanism is two-legged. Primary: the triggering context writes a close signal to localStorage, which the popup — listening for storage events from same-origin contexts — honors by closing itself (no window re-grasp involved). Fallback: the triggering context re-grasps the popup via `window.open('', 'bankteller_sandbox_credentials')` (returns the existing window without navigating it; a script-opened window remains script-closable even after its opener navigated away) and calls `.close()` — covering a popup that missed the signal (e.g., it was still loading when the signal fired). Both legs SHALL be guarded by the open-state marker the popup maintains in localStorage (set on load, cleared on unload): a re-grasp when no popup exists would create a new blank window and immediately close it — a visible flash, and a common case (every credential-less bank's callback return, popup-blocker suppression, manual close mid-flow). When the marker is absent the triggering context SHALL skip the attempt entirely. The attempt SHALL be null-safe and silently non-fatal (a blocked or failed close never breaks the triggering flow).

Edge cases — the route SHALL specify a presentation for every failure mode. It SHALL never render an indefinite waiting indicator outside the loading state, and it SHALL never echo raw query parameters in error copy (the parameters are untrusted input; only data resolved from the API response is rendered):

1. **Loading**: while the list fetch is in flight, a quiet brass waiting indicator renders.
2. **Missing or malformed parameters** (absent or empty `name`/`country`): the error presentation renders — "Unable to load credentials for this bank. Please return to the main tab." — with no API call made.
3. **Unauthenticated** (no session cookie — expired session, or the URL opened long after the flow): the `GET /api/aspsps` call returns 401; the same error presentation renders (no auth redirect inside the popup window).
4. **Unknown bank** (no exact `{name, country}` match in the list — typo, stale URL, wrong environment): the error presentation renders.
5. **Bank without sandbox credentials** (the matched bank carries no sandbox users and is not a whitelisted credential-less bank — e.g. the URL opened in a production deployment): the error presentation renders — "no sandbox credentials" is a meaningful answer, not a crash.
6. **Credential-less sandbox bank** (whitelisted, no users): the credential-less presentation renders, same as the in-wizard panel.
7. **API failure** (non-401 error or network failure): the error presentation renders with a retry affordance.

#### Scenario: Popup renders the panel across the redirect
- **WHEN** the popup opens with valid `name`/`country` parameters and the bank resolves with sandbox users
- **THEN** the popup renders the credentials panel (identical component and theme, minus the "Pop out" affordance) with the bank identity header, and remains usable while the main tab sits on the bank's authorization page

#### Scenario: Continue auto-opens the popup
- **WHEN** a sandbox user clicks "Continue to your bank" on AuthProgress for a bank carrying sandbox users
- **THEN** the popup opens synchronously from the click handler (deterministic window name) BEFORE the auth request is initiated and the redirect happens, and the panel's note announced this behavior

#### Scenario: Callback return closes the credentials popup
- **WHEN** the authorization flow returns the main tab to the callback route and the credentials popup is open
- **THEN** the popup closes automatically on callback load — re-grasped by the deterministic window name and closed, regardless of the callback's outcome (success, error, or out-of-band code entry)

#### Scenario: Callback return without an open popup is a no-op
- **WHEN** the callback route loads and no credentials popup is open (credential-less bank, popup-blocker suppression, or manual close mid-flow)
- **THEN** the open-state marker is absent, the close attempt is skipped entirely, and no blank window flashes

#### Scenario: Canceling from the wizard closes the popup
- **WHEN** the user takes the auth-progress back affordance's abandon action with the credentials popup open (cancel-linking answers with a 302 to the dashboard)
- **THEN** the popup closes on dashboard entry, and a later Continue opens a fresh popup

#### Scenario: Within-flow back keeps the popup open
- **WHEN** the user takes the within-flow back at the auth-progress step (initial setup) with the popup open
- **THEN** the popup stays open — the user is still inside the authorization flow — and refreshes with the selected bank's credentials on the next Continue

#### Scenario: The popup closes itself on the close signal
- **WHEN** a triggering context (callback route or dashboard entry) writes the close signal and the popup is open
- **THEN** the popup closes itself on the storage event; a popup that missed the signal (e.g., still loading) is closed by the re-grasp fallback

#### Scenario: Credential-less bank skips the auto-open
- **WHEN** a sandbox user clicks "Continue to your bank" on AuthProgress for a credential-less bank (whitelisted, or `sandbox` field with empty users)
- **THEN** no popup opens, no auto-open note rendered beforehand, and no "Pop out" affordance is present — the handler proceeds directly to the auth request and redirect

#### Scenario: Pop out recovers a blocked auto-open
- **WHEN** a popup blocker suppressed the auto-open (or the user closed the popup)
- **THEN** the "Pop out" affordance on the panel opens the popup on demand

#### Scenario: Missing parameters render the error presentation
- **WHEN** the route loads without usable `name`/`country` parameters
- **THEN** no API call is made and the error presentation renders — never a blank page or an indefinite spinner

#### Scenario: Unauthenticated popup renders the error presentation
- **WHEN** the route loads without a valid session cookie and the list fetch returns 401
- **THEN** the error presentation renders inside the popup — the popup is never redirected to the login screen

#### Scenario: Unknown bank renders the error presentation
- **WHEN** the route loads with parameters that match no bank in the list
- **THEN** the error presentation renders, without echoing the raw parameter values

#### Scenario: Bank without sandbox credentials renders the error presentation
- **WHEN** the route resolves a bank that carries no sandbox users and is not whitelisted credential-less
- **THEN** the error presentation renders — including when the URL is opened in a production deployment

#### Scenario: Credential-less bank renders the access variant
- **WHEN** the route resolves a whitelisted credential-less bank
- **THEN** the `SANDBOX ACCESS` presentation renders, same as the in-wizard panel

### Requirement: Zero-account notice on first-connection import

The wizard's initial-import step SHALL detect the zero-account condition on the onboarding first connection ONLY — when the first `eb_sessions` row ever created yields an empty account list at import. The "first connection ever" predicate SHALL derive from a server-side first-connection signal: the auth callback computes "this pending import belongs to the first-ever connection" at the merge (inside the merge transaction: a 0→1 `eb_sessions` transition for a user who has NEVER onboarded — transition AND ever-onboarded marker absent; the marker survives connection removal by design, so a remove-all-then-reconnect's bare 0→1 transition does NOT arm the signal, while a post-re-registration connect does — the purge clears the marker) and carries it alongside the pending-initial-import one-shot — exposed to the SPA on the state read and consumed with it. The CURRENT marker value CANNOT serve as the predicate: the marker flips to true inside the merge transaction at the callback, BEFORE the redirect cold boot lets the SPA read it — keying the detection on the post-merge marker read makes the genuine first connection indistinguishable from an ever-onboarded reconnect (the marker reads true in both cases) and the notice unreachable on its only intended path. The signal-based predicate also makes the remove-all-then-reconnect case honest by construction: the surviving marker gates the signal, and the notice MUST NOT fire even when the wiped client mode flags read onboarding-mode on the redirect path. (The ever-onboarded marker retains its routing role unchanged — resolver rung and auth-failure guard; only the notice's first-connection truth moves to the signal.) (Transitional tolerance: when the first-connection signal is absent — a server predating the change — the detection falls back to the ever-onboarded-marker reading, itself falling back to the mode-snapshot behavior when that is absent too; the tolerances exist only until the signal is present, never as parallel derivations.) The detection SHALL NOT fire in add-mode (the system is already working — the user can act on the empty result from the dashboard's standing empty state) nor on re-authorization (narrowing to zero accounts is covered by the missing-accounts dialog per the `bank-connection-management` capability). The notice is suggestive, never gating: the connection SHALL be stored regardless of the user's choice — the onboarding completion condition does NOT change (a bank returning an empty list can be a bank-side glitch; gating onboarding completion on a system state outside BankTeller's control violates the intent principle). The import step SHALL render a brass `DecisionBox` (Tier 3) with reassuring copy: the authorization succeeded and is stored; most banks require explicitly ticking accounts during the bank's own authorization flow. The footer offers "Continue to dashboard" (quiet, left) and "Connect another bank" (loud forward, right — re-enters bank selection mid-flow; the just-connected bank correctly appears blocked-connected there per the SPA BankSelection step modification in this change).

#### Scenario: Zero-account first connection shows the notice
- **WHEN** the onboarding first connection's import completes with an empty account list (the auth callback set the first-connection signal at the 0→1 merge; the state read consumed it alongside pending-initial-import)
- **THEN** the import step renders the suggestive brass notice (authorization stored, accounts likely need explicit ticking at the bank) with the "Continue to dashboard" / "Connect another bank" footer actions

#### Scenario: Continue stores the connection and routes to the dashboard
- **WHEN** the user chooses "Continue to dashboard" on the zero-account notice
- **THEN** the connection is stored, onboarding completes (the completion condition is unchanged — accounts are not required), and the SPA routes to the dashboard's standing empty state

#### Scenario: Connect another bank re-enters bank selection
- **WHEN** the user chooses "Connect another bank" on the zero-account notice
- **THEN** the wizard re-enters bank selection mid-flow, with the just-connected bank presented as blocked-connected (the honest already-connected explanation)

#### Scenario: Add-mode import shows no notice
- **WHEN** an add-mode connection's import completes with an empty account list
- **THEN** no zero-account notice renders (the system is already working; the dashboard's standing empty state carries the presentation)

#### Scenario: Remove-all-then-reconnect does not re-fire the notice
- **WHEN** an ever-onboarded user removes all connections (the session rows are deleted; the ever-onboarded marker SURVIVES the removal by design), then reconnects a bank whose authorization shares zero accounts, and the redirect cold boot wipes the client mode flags
- **THEN** the merge IS a 0→1 session transition, but the surviving marker gates the first-connection signal (the signal fires only on a transition for a user who has NEVER onboarded — marker absent), and the notice does NOT fire — the connection is an add-flow connection regardless of what the wiped mode snapshot reads

### Requirement: Persisted flow records for bank-redirect flows

The system SHALL persist flow records for both Enable Banking redirect flows (the auth flow and the email-link onboarding flow) in a server-side database table keyed by an opaque, cryptographically random state token (the OAuth/AIS `state` parameter value). A flow record SHALL carry: the state token, the flow kind (`bank_auth` | `email_link`), the owning username, a status, a created-at timestamp, and an expiry (`STATE_TTL_MINUTES` from `.env`, default 60). Record payloads and outcome fields are flow-kind-specific: a `bank_auth` record's payload carries the ASPSP data staged at auth initiation (logo URL, BIC — consumed by the callback's merge) and, after the callback, the outcome fields (`pending_initial_import`, `first_connection_import`, `auth_error`, `auth_error_kind`, `authorization_id`); an `email_link` record's payload carries the email-link flow context (email, redirect URL, captured `oobCode`, cached tokens). Expired records SHALL be pruned lazily on access. The state token SHALL be the only correlation between the outbound redirect and the inbound callback — no HMAC, no JWT, no encodable payload; the token's unguessability plus the database lookup is the gate. The state token's TTL bounds the window in which a returning, valid single-use bank code can still be correlated — the code remains the actual completion gate.

#### Scenario: Auth flow creates a record
- **WHEN** `POST /api/auth` succeeds
- **THEN** a flow record exists with a fresh random state token, the session owner, kind `bank_auth`, status pending, the staged ASPSP logo URL and BIC in its payload, expiring after `STATE_TTL_MINUTES`

#### Scenario: Email-link flow creates a record
- **WHEN** onboarding starts the email-link flow
- **THEN** a flow record exists with a fresh random state token, the session owner, kind `email_link`, and the email-link context payload

#### Scenario: Expired record is not consumable
- **WHEN** a callback or poll arrives with a state token whose record is past expiry
- **THEN** the record is treated as unknown (pruned) and the flow is not completed

#### Scenario: Restart survival
- **WHEN** the server restarts between flow initiation and callback
- **THEN** the flow record survives (persisted storage) and the callback completes normally

#### Scenario: TTL is configurable
- **WHEN** `STATE_TTL_MINUTES` is set in the environment
- **THEN** flow-record expiry uses that value; when unset, 60 minutes applies

### Requirement: Session-independent auth callback

The Enable Banking auth callback (`GET /enable-banking-callback` with `code` + `state`) SHALL complete the authorization WITHOUT requiring a live session: it SHALL look up the flow record by the state token, and on a live record exchange the single-use code and persist the merge result server-side (the existing `eb_sessions`/`accounts` merge, including the ASPSP logo URL and BIC from the record's staged payload). The outcome SHALL be written INTO the flow record — the callback SHALL NOT write to any session. The outcome fields are: `pending_initial_import` (the wizard import-step signal), `first_connection_import` (the first-ever-connection signal per the zero-account notice requirement), and on failure `auth_error`/`auth_error_kind`/`authorization_id`. The outcome SHALL surface to the record owner's next authenticated view, consume-once. After completing, the callback SHALL serve the SPA bundle; if the owner has no live session at that moment, the SPA's login gate routes them to login, and the outcome surfaces after login. A state token with no live record SHALL be rejected (no code exchange). **Supersede semantics:** a new `POST /api/auth` by the same owner SHALL discard that owner's unconsumed `bank_auth` outcome records (a pending outcome always refers to the latest attempt only); the cancel-linking endpoint and the onboarding completion endpoint on application (re-)registration SHALL likewise discard the owner's unconsumed `bank_auth` outcomes (a recorded failure or pending signal refers to the abandoned/defunct flow). An authenticated user may only consume outcomes of records they own.

#### Scenario: Session expired at the bank site
- **WHEN** the user completes authorization at their bank and returns to the callback with a valid state token but an expired session
- **THEN** the code is exchanged, the connection is merged and persisted (including logo and BIC from the record's staged payload), the outcome is stored in the flow record, and the user is routed to login — after login the dashboard shows the completed connection and its signals

#### Scenario: Server redeploy during the bank visit
- **WHEN** the server restarts while the user is at the bank site
- **THEN** the callback still completes (persisted flow record) and no consent is lost

#### Scenario: Unknown state token
- **WHEN** the callback arrives with a state token that has no live flow record
- **THEN** the code is not exchanged and the callback reports the flow as expired/unknown

#### Scenario: Outcome consumed once by the owner
- **WHEN** an auth flow completes with an outcome (import-pending signal, first-connection signal, or failure diagnostics)
- **THEN** the outcome surfaces exactly once at the owning user's next authenticated view, and is not visible to any other owner

#### Scenario: Failure outcome without a session
- **WHEN** the code exchange or merge fails at the callback
- **THEN** the failure diagnostics are stored in the flow record and surface at the owner's next authenticated view — the callback never writes to a session

#### Scenario: New attempt supersedes a pending outcome
- **WHEN** the owner starts a new `POST /api/auth` while a previous attempt's failure outcome is still unconsumed
- **THEN** the pending outcome is discarded — only the latest attempt's outcome can ever surface

