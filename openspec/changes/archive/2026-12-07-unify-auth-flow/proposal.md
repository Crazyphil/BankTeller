# Proposal

## Why

The authorization information step is reached through three different timing models: sandbox and already-linked selections wait on the bank list, production linking waits on LinkingProgress, and re-authorization navigates first and waits on AuthProgress. This makes the same request feel different by entry path, leaves the direct-entry wait on a step the user is about to leave, and prevents AuthProgress's ratified in-button feedback and sandbox race protection from being exercised consistently.

## What Changes

- Make every in-session authorization initiation navigate to AuthProgress before `POST /api/auth` begins; a successful response only arms the redirect URL and no longer performs navigation.
- Apply one navigate-first contract to sandbox selection, already-linked/resume selection, LinkingProgress automatic and manual completion, re-authorization, and retry. Production linking itself and its polling states remain unchanged.
- Keep AuthProgress's consent guidance, credentials UI, and forward button mounted while authorization starts, using the existing disabled in-button spinner and wait tooltip on every path.
- Surface an immediate auth-initiation failure on AuthProgress through the existing kind-based failure panel and retry action instead of leaving a raw link error on the originating step.
- Preserve synchronous sandbox-credentials popup opening on the explicit Continue/retry gesture, catalog-failure degradation, cold-boot no-auto-start behavior, and LinkingProgress poll lifecycle semantics.
- Add regression coverage for navigate-before-request timing, identical waiting behavior across entry paths, failure/retry behavior, and the linking-poll handoff.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `onboarding`: unify the SPA BankSelection, LinkingProgress, and AuthProgress requirements around navigate-first authorization initiation and AuthProgress-owned waiting/failure feedback.

## Impact

- Frontend flow logic in `AppViewModel.kt`, especially `linkAccounts`, `checkLinkStatus`, `advanceToAuthAfterLinking`, `continueResumeWithBank`, re-authorization/retry, and `startAuth`.
- AuthProgress presentation in `onboarding/OnboardingScreen.kt` and its existing failure/wait components.
- Frontend view-model and browser regression tests.
- No server endpoint, API payload, database, transaction-sync, navigation-shell, design-token, or dependency changes.
