# Proposal

## Why

A full consistency audit of DESIGN-LANGUAGE.md (23 contradictions, 15 stale/drift findings, 8 structure findings) confirmed the document's recurring defect class: normative tables and prose were amended separately for so long that they contradict each other, with code landing on either side (the wordmark and currency-order cases were user-visible instances of a systemic pattern). The document also drifted from its purpose: it became an inventory of what exists (per-screen enumerations, component tables, migration-era sections) instead of a general guide for how to design the app — the inventory is exactly the surface that cannot be kept in sync. One ruling from the audit is also a visible UI change (mobile touch targets), which rides here so the audit's findings, the rulings, and the repair land as one coherent archive.

## What Changes

- **A restructure of DESIGN-LANGUAGE.md per the user's philosophy ruling**: the document is a general design guide, not a documentation of what exists. Principles, tokens, decision rules, and patterns stay and are strengthened; per-screen enumerations and component inventories are generalized into patterns; §13 (the migration plan — every phase long executed) is removed as historical; the "(to create)" speculative components are deleted (the document's own "define only what is used" rule); §6.1.10–§6.1.20 (eleven transaction-feature rules nested under "M3 Components in Use") move to a Transactions-surface section (or become pattern statements).
- **The audit's contradiction fixes** (Phase 1, code-as-authoritative): the wizard eyebrow (labelSmall/brassText, not displaySmall/gold — aligning with the document's own "brass never body text" rule), the tab-bar surface set (three tabs, matching code and the app-navigation spec), the icon tier (28dp), CropSignaledScroll's wrapped-scopes list (the §6.1.4 exemptions govern), BankAvatar's shape (CircleShape), the em-dash/local-copy copy reconciliation, the M3 table's retired raw-CircularProgressIndicator row, "three tiers" → four, and the three broken cross-references; the missing **currency-order rule** (alphabetical by ISO code, app-wide) is finally written into the document, retiring the "per the dashboard hero's convention" delegation that encoded the EUR-first bug.
- **The four audit rulings, written as decision rules**:
  - **The Affordance Test for `primary`**: primary is strictly an interactive affordance signal (responds to a pointer press/click as its primary function); non-interactive text and structure never render primary (form section headers → onSurface; the legal section tick → brass, the existing ornament token; the accordion keeps primary — it passes the test, recorded with its rationale).
  - **Section-header class routing** absorbed by the above: the two out-of-class treatments align to the class.
  - **Mobile touch targets (Option A, user-ruled)**: §9 keeps 48dp as the mobile target for PRIMARY controls; the dense tier is a named desktop exception (with the WCAG citations corrected: 2.5.8 AA = 24×24 with spacing/inline exceptions, 2.5.5 AAA = 44×44, Material = 48dp — the document's current "44×44, WCAG 2.5.8" cites a number that does not exist); the ~10 genuine primary controls gain a mobile-only expansion via one shared `mobileTouchTarget()` modifier (desktop visually untouched — the rows grow to 48dp only on phones); the two sub-floor clears (18/20dp) gain compliant footprints; the §6.1.1 Standard-tier "48×48" fiction is corrected (Compose applies no minimum — either enforced in the shared buttons or recorded as a target).
  - **The tab-bar surface set** reconciled to three tabs everywhere.
- **The process hygiene rule, written into the document's own conventions**: every table cell or diagram that states a type role, color token, or size must cite its owning section, and a prose change that contradicts a table must update the table in the same edit — the structural fix for the defect class this change exists to repair.
- **The touch-target spec deltas** (from the origin research): bank-connection-management gains the mobile clause; onboarding's two contradicting touch-target paragraphs reconcile; transaction-overview's filter-deck requirement names the chips' compact target; design-system-theme (or accessibility) gains the enforceable mobile-touch-target requirement with the dense-tier exception; the WCAG record's over-broad "2.5.8 exempted" verdict is corrected to a real conformance claim (28/36dp ≥ 24px, with spacing/inline-exception evidence for the sub-24 controls).

## Capabilities

### New Capabilities

None (no new capability directory; the touch-target rule joins `design-system-theme` as the system-level home unless the reviewer judges `accessibility` the better fit).

### Modified Capabilities

- `design-system-theme`: the mobile touch-target requirement (48dp target for primary controls on <480dp, the dense tier's named desktop exception, the corrected WCAG citations); the spec-level consequences of the restructure (any spec-pinned treatment the document amendment changes).
- `bank-connection-management`: the connection card's actions (Remove, Refresh authorization, inline delete) and the compact back affordance gain the mobile touch-target clause (48dp hit boxes on <480dp, visual treatment unchanged).
- `onboarding`: the sandbox credentials panel's two contradicting touch-target paragraphs reconcile to one rule; the wizard's standard-tier target correctness.
- `transaction-overview`: the filter deck's facet chips and search field gain the compact hit-target clause; the Today pill and recovery links gain the mobile target.
- `account-overview`: no delta expected (the metadata strip already honors the mobile rule by design — verification scenario only, per the origin research).

## Impact

- **Code**: `:app:web` — one shared `mobileTouchTarget()` modifier (or equivalent composition local) next to `DenseWash.kt`; the ~10 primary-control call sites (SettingsScreen connection footer + back affordance, TransactionsScreen chips/Today pill/recovery links/DenseTextField compact variant); the two sub-floor clear buttons; optionally the shared button components' minimum-interactive restoration. Zero visual change on desktop; phones gain larger hit boxes only.
- **Docs**: DESIGN-LANGUAGE.md — the restructure, the contradiction fixes, the rulings, the hygiene rule (the bulk of the change; agent-reviewed only, per the user: no manual surface to test).
- **Tests**: a regression assertion for the primary controls' compact minimum size (JVM/UI, alongside the color-contrast test pattern); the contrast and semantics suites stay green.
- **Out of scope**: any restyle beyond the rulings (the restructure changes no treatment without a recorded ruling behind it); the parked 720dp section-rail upgrade for legal pages; new capabilities.
