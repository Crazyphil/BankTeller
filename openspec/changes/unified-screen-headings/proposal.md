# Proposal

## Why

The app has three screen-level headings, each invented by its surface: the dashboard greeting renders Fraunces `headlineMedium` centered at Normal weight, the Transactions title renders Fraunces `headlineMedium` left-aligned at Bold, and the Settings bank-connections header renders Inter `titleLarge`. The design language (§2.2) governs font families and their M3 role mappings but defines no heading classes — which role a screen title uses, its alignment, its weight — so every page improvises the visual layer. The semantic layer is already unified (`screenHeading` modifier, enforced by `SemanticsContractTest`); the visual layer has no shared component, which is why the drift was possible. A screen title is the most repeated element in the app: it must be one system, not N opinions.

## What Changes

- **A heading-class system** in DESIGN-LANGUAGE.md: defined classes (screen title, section header) with pinned role, family, weight, alignment, and spacing — leaving no slot for per-screen improvisation.
- **Unified screen titles**: every CLASS-MEMBER screen title (dashboard greeting, Transactions, Settings screen title, wizard step titles, the sandbox credentials screen's bank header) renders ONE treatment through the shared component — per the user ruling "unify everything", the dashboard's centered welcome becomes a normal left-aligned screen title; two surfaces are ruled NON-MEMBERS: the login/callback "BankTeller" heading is the brand wordmark (chrome — keeps its centered lockup), and the legal pages' document titles keep their `headlineLarge` letterhead as the class's one documented size exception.
- **A shared `ScreenTitle` component** in `ui/components`: the single visual composer for the screen-title class (wrapping the existing `screenHeading` semantics), so screens physically cannot improvise — the same consolidation pattern as the shared dense text field.
- **Section headers** (Settings' "Bank connections" etc.) remain a distinct, defined class (Inter `titleLarge` in its established header-row pattern) — the divergence that motivated this change was within the screen-title class; the class distinction itself is legitimate hierarchy, now written down.
- **DESIGN-LANGUAGE.md §2.2 amendment**: the typography section gains the heading-class definitions (screen title: Fraunces headline, pinned weight/alignment; section header: Inter titleLarge).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `design-system-theme`: the heading-class system (screen title vs. section header classes, their typography/alignment/weight contracts), the `ScreenTitle` component specification, the typography-definitions clarification, and the WizardScaffold's step-title migration into the class.
- `semantic-ui-primitives`: the screen-headings requirement extends to state that class-member screen titles render through the shared `ScreenTitle` component (visual consolidation on top of the existing semantic unification; the wordmark and letterhead non-members keep their direct compositions by ruling).
- `account-overview`: the dashboard greeting's presentation changes from a centered ceremony element to the unified screen-title treatment.
- `app-navigation`: the Settings and Transactions screen titles render through the unified treatment; the sections' header rows stay in their own class.

## Impact

- **Code**: `:app:web` — new `ScreenTitle` component (`ui/components`); `DashboardScreen` (greeting), `TransactionsScreen`, `SettingsScreen` (screen-level title only), `WizardScaffold` (step titles), the sandbox credentials screen's bank header. The login/callback wordmark and the legal document titles are deliberately NOT migrated (non-members by ruling). No server changes; no data changes.
- **Tests**: `SemanticsContractTest` extends to assert the shared component (headings still announce); a visual-consistency check wherever the project runs visual assertions.
- **Docs**: DESIGN-LANGUAGE.md gains the heading classes in §2.2 (with the non-members), and the sections pinning retired or scoped treatments are amended: §5 (wizard title annotation), §6.4 (wordmark scoping note), §6.5 (letterhead exception note), plus §2.2's "ceremony titles" phrase sweep.
- **Out of scope**: section-header restyling (they stay as defined by their surfaces' specs), body-text hierarchy, mobile-specific title behavior (unless the component work reveals a need).
