# Design

## Context

`AppViewModel.startAuth` currently owns the request and navigates to AuthProgress only in its success branch. Its callers therefore split into two models: direct sandbox/already-linked/resume entries wait on their source step, while re-authorization explicitly navigates before calling it. The LinkingProgress `done` and successful manual-check paths also inherit success-triggered navigation. A suspended request is the decisive test seam: before it completes, the user must already see AuthProgress.

AuthProgress already implements the ratified Pattern B wait: readable content stays mounted and the disabled forward button carries `WaitingIndicator.Inline` plus a disabled-only tooltip. The sandbox catalog predicate already avoids gating when the selected bank itself supplies the credentials; it gates only while the target is unresolved and the catalog is loading. The archived `transaction-sync` D10 withdrawal history rules out placeholder cards, secondary status rows, full-page replacement, and enabled-button tooltips.

## Goals / Non-Goals

**Goals:** one synchronous navigate-before-request boundary for every authorization initiation; one AuthProgress wait/failure experience; no skipped caller, including the manual LinkingProgress fallback; deterministic tests that observe state while the auth request is suspended.

**Non-Goals:** changing link-account initiation, poll cadence or terminal states, server routes/payloads, callback routing, visual tokens/components, or the cold-boot rule that an auth request starts only on an explicit user gesture.

## Decisions

### D1 — `startAuth` is the single navigate-first boundary

At function entry, after caller-side bank/PSU validation has succeeded, `startAuth` SHALL synchronously clear stale redirect/failure state and set `onboardingStep = AuthProgress` before setting the busy flag or launching the request coroutine. Its success branch only sets `authRedirectUrl`; the success-time navigation assignment is removed.

Centralizing the transition is safer than adding navigation independently to the sandbox, resume, and poll-done callers: the same function also serves manual link-status completion, re-authorization, cold-stage retry, and future callers. Re-authorization may retain its explicit mode/screen setup, but no longer relies on a distinct authorization timing contract. Direct-to-auth Connect/resume actions consequently navigate immediately; production link-first Connect still performs `POST /api/link-accounts` and is unchanged.

Alternative — navigate in each caller: rejected because it duplicates a critical ordering rule and makes the manual completion path easy to miss. Alternative — keep success-triggered navigation: rejected because it preserves the source-step wait and inconsistent failure surface.

### D2 — AuthProgress owns the request wait, without reviving withdrawn visuals

Navigation first lets the existing AuthProgress forward slot observe the initial request exactly as it already observes re-authorization and retry. The shared auth-target derivation MUST also include the current bank-list selection after the re-authorization and server-stage fallbacks (the same precedence `retryAuth` already uses): today `authRetryBank` omits that selection, so the pre-response forward slot would otherwise render nothing on a first add/onboarding entry. With the target available, the pending button remains mounted and disabled with the leading 16dp brass indicator, always-visible label, and "Contacting <Bank Name>…" / fallback tooltip. Success merely enables the same button with the redirect URL. No additional status line, placeholder, zone spinner, or enabled-state tooltip is introduced.

A first entry does not arm automatic redirect: the user reads the consent guidance and explicitly clicks Continue after the URL arrives. Existing retry and cold-stage restoration clicks keep their armed follow-through. The sandbox credentials popup remains synchronous inside those explicit click handlers, before request/redirect work, preserving browser user activation.

### D3 — Immediate initiation failures reuse the AuthProgress failure model

On `StartAuthResult.Error`, the view model remains on AuthProgress and records an in-session technical authorization failure for the existing kind-based `AuthFailurePanel`; the raw provider/client message remains diagnostics-only rather than a second visible error line. The panel's existing retry action starts a fresh request with the same bank triple. A new attempt clears the displayed failure and restores the in-button wait; success arms the redirect. This replaces the current `linkError`-only outcome, which is invisible on BankSelection after navigate-first and would otherwise be a second, inconsistent presentation on AuthProgress.

Callback-originated failure state and dashboard notices are unchanged. Alternative — show the existing raw `linkError` on AuthProgress: rejected because the change's purpose is one failure panel/retry contract, not relocation of a second error style.

### D4 — LinkingProgress changes only at the authorization handoff

A received `done` still terminates and clears the poll before `advanceToAuthAfterLinking` runs. That helper resolves the same bank triple and calls the centralized navigate-first `startAuth`; the auth wait is then observed on AuthProgress. Successful manual `checkLinkStatus` completion uses the same boundary. `unconfirmed`, `cancelled`, `failed`, and `unavailable` remain on LinkingProgress with their existing UI.

`relinkAccount` is untouched: its poll stays stopped throughout the re-link POST, success only arms Waiting against the fresh server-stored sessionid, and polling restarts only when the fresh linking tab is opened. `startLinkingSessionPoll` retains its initial delay, five-second cadence, transient-failure tolerance, and terminal-state handling.

### D5 — Preserve catalog semantics; test the newly reachable wait surface

No new catalog gate is added. A sandbox bank already selected from the loaded catalog remains immediately resolvable and is not artificially disabled; an unresolved target still gates while the catalog is Loading and releases on Loaded/Error exactly as D10 specifies. Regression tests cover the sandbox direct-entry auth wait plus the existing unresolved-catalog race, rather than claiming that every path must wait for a catalog it already has.

View-model tests use a controllable suspended `startAuth` result to assert AuthProgress and busy state before completion for direct sandbox, already-linked/resume, poll-done, and manual-check entries. Existing predicates and browser/manual checks cover the in-button presentation, failure/retry, and unchanged linking lifecycle.

## Risks / Trade-offs

- [A late auth response after the user leaves AuthProgress could arm stale state] → Clear redirect state at each new attempt and retain explicit Continue consumption; success never navigates or redirects by itself on first entry.
- [Mapping request failure into the existing failure state could be confused with callback failure routing] → Keep it in-session only, use the established technical kind, and leave server-derived routing flags and dashboard callback notices unchanged.
- [Navigate-first could bypass the sandbox popup's browser gesture] → Do not open the popup during automatic initiation; preserve synchronous opening only in explicit Continue/retry click handlers.
- [Moving the wait could accidentally alter linking poll behavior] → Restrict edits to the post-done/manual-success handoff and pin the re-link window and poll timing with focused tests.

## Migration Plan

This is a client-side behavior change with no persisted-state or API migration. Deploy with the normal single-image release. Rollback restores success-triggered navigation and the previous failure presentation without data compatibility concerns.
