# Tasks

## 1. design-system-theme — document repair and the global policy

- [ ] 1.1 Restructure DESIGN-LANGUAGE.md per the philosophy ruling: generalize ALL ELEVEN of §6.1.10–§6.1.20's feature rules into reusable decision rules per design.md's T2 row (debit-color invariant, computability boundary, pinned filter deck, Pending badge vocabulary → status-vocabulary rule, End-of-stream ledger stamp → ledger stream-termination rule, upcoming horizon, running-balance projection, local-copy projection, Jump-to-Today pill → scroll-affordance rule, wait-pattern boundary, tooltip justification, SANDBOX gating — never mere relocation); remove §13 (migration history); delete the "(to create)" speculative components AND their stale references (ResumeCard, TransferArrow, GuillochePattern; §9's mobile transfer-route row, §11's "transfer arrow, guilloche"); prune §6.2 to reusable template/pattern contracts; consolidate the heading-class non-member rule to one normative statement with cross-references, enumerating the legal section headers (titleMedium + brass tick) as non-members; renumber the dissolved §6.1.1a.
- [ ] 1.2 Apply the contradiction and stale-finding doc fixes per design.md's disposition table (C2, C4, C7–C24 — including C21's static-confirmation scoping and the review-found C24 focus-brass → primary-focus correction; S2–S4, S6–S14 — S7 sweeping every "dashboard greeting" reference; T3–T7) — the table is the exhaustive checklist; every row must land or carry a recorded reason.
- [ ] 1.3 Write the Affordance Test into §3 (primary = interactive affordance signal only), amend §4 Tier 2 form-group headers to titleSmall with an explicit SemiBold override in onSurface, and move §6.5's legal section tick from primary to the ornament brass token; record why the Settings account-list "Show N more accounts" expander's primary is correct (it toggles expansion — a control), distinct from the dashboard consent accordion's brassText/danger titles. The code-side restyles are tasks 1.9/1.10.
- [ ] 1.4 Write the two-class mobile touch-target policy into §9 (48dp compact target for primary controls, including the global balance-sync refresh control; dense chrome on every form factor under WCAG 2.5.8's 24×24 floor with spacing/inline exceptions); correct the citations in §6.1.1/§6.1.2 (2.5.8 AA = 24×24 CSS px; 2.5.5 AAA = 44×44; Material = 48dp); replace §1's now-false "*exempted* (e.g. §6.1.1's WCAG 2.5.8 arguments)" example with a genuine exemption; annotate the §6.1.1 tier table (Inline Text XS / Inline Icon Action rows) with the policy pointer (compact PRIMARY controls in these tiers gain the 48dp hit area; dense chrome keeps `Dp.Unspecified`); harmonize §9's mobile boundary to <480dp; and reconcile the Standard-tier 48×48 claim with the verified framework behavior (IconButton applies the platform minimum by default; the shared buttons per task 1.8).
- [ ] 1.5 Write the process hygiene rule into the document's conventions: every table cell/diagram stating a type role, color token, or size cites its owning section, and prose changes that contradict a table update the table in the same edit.
- [ ] 1.6 Write the alphabetical ISO-code currency-ordering rule app-wide and retire the "per the dashboard hero's mixed-currency convention" delegation.
- [ ] 1.7 Fix the wizard eyebrow in the §5 diagram and the §2.2 Fraunces role: Inter labelSmall/brassText uppercase chrome, matching the shipped code and the WizardScaffold spec delta.
- [ ] 1.8 Implement the shared compact-width hit-box modifier in `ui/components` (≥48dp hit area at <480dp, no-op at ≥480dp, dense visuals unchanged) and apply it to the shared ActionButton/QuietButton so the standard tier's compact targets are real (wizard footer, dialog actions).
- [ ] 1.9 Verify the shared ActionButton/QuietButton's current compact hit-box behavior against the pinned CMP version first (IconButton applies the platform minimum interactive size by default — the dense opt-out exists because of it; Button/TextButton's behavior must be checked, not assumed) and guarantee ≥48dp compact hit boxes through the shared modifier where not already guaranteed; the regression test (6.1) asserts the outcome either way.
- [ ] 1.10 Restyle the two Affordance-Test violation sites: OnboardingScreen.kt:885–889's "Account type" form-group header → titleSmall + explicit FontWeight.SemiBold override + onSurface (the titleSmall token itself is Medium), and LegalDocument.kt:100–105's legal section tick → the ornament brass token (not brassText).

## 2. bank-connection-management — connection actions

- [ ] 2.1 Apply the shared modifier to the SettingsScreen ConnectionFooter actions: "Remove" (:1701), quiet "Refresh authorization" (:1741), prominent "Refresh authorization" (:1791) — 28dp visuals unchanged, ≥48dp hit boxes at <480dp only.
- [ ] 2.2 Apply the shared modifier to the per-account inline local-copy delete affordance (SettingsScreen.kt:1848).
- [ ] 2.3 Apply the shared modifier to the compact drill back affordance (SettingsScreen.kt:540).

## 3. onboarding — panel conformance check

- [ ] 3.1 Verify the sandbox credentials panel matches the reconciled spec: copy buttons keep their 24×24dp footprint on mobile with the stacked label-above-value layout and spacing-exception-preserving row spacing (no 44/48dp inflation; no code change expected — the amendment reconciles the spec's two contradicting paragraphs to the shipped behavior).

## 4. transaction-overview — primary controls

- [ ] 4.1 Apply the shared modifier to the filter deck's facet chips (TransactionsScreen.kt:1511) — dense chip visuals, ≥48dp hit boxes at <480dp.
- [ ] 4.2 Give DenseTextField (ui/components/DenseTextField.kt:82) a compact-width ≥48dp hit-box variant used by the deck's search field (36dp visuals unchanged).
- [ ] 4.3 Apply the shared modifier to the Today pill (TransactionsScreen.kt:2100) — 32dp pill visuals unchanged.
- [ ] 4.4 Apply the shared modifier to the recovery actions: "Reset filters" (:892) and "Try again" (:933).
- [ ] 4.5 Raise the sub-floor clear glyphs to ≥24dp footprints with spacing-exception-preserving spacing: the active-filter pill clear (:1582, 18dp) and the search-field clear (:1098/:1202, 20dp) — at every width.

## 5. accessibility — verdict record

- [ ] 5.1 Confirm the superseding WCAG 2.5.8 *conforms* verdict stands in this change's design.md with its per-tier evidence, and that the archived wcag-color-conformance record is not edited.

## 6. Verification

- [ ] 6.1 Add a regression assertion for the primary controls' compact minimum hit boxes and desktop invariance (`runComposeUiTest`, following the `SemanticsContractTest` pattern — not the hermetic contrast-test pattern); include the ≥24dp clear-glyph floors.
- [ ] 6.2 Run the color-contrast and semantics contract suites — green.
- [ ] 6.3 Verify the account-overview metadata strip still honors its expanded mobile targets after the system-level rule lands (agent-driven; no spec delta — account-overview/spec.md:222 already requires it).
- [ ] 6.4 Run the container browser tests (`:app:web:containerWasmJsBrowserTest`) and `:server:test`.
- [ ] 6.5 `openspec validate design-language-consistency` — clean.

## Manual verification

The document repair is agent-reviewed only (user ruling — no manual surface to test there). For the visible half:

- [ ] M.1 At a phone-width viewport (<480dp): the Settings connection card's actions, the compact back affordance, the Transactions facet chips/search/Today pill/recovery actions, and the wizard footer actions all have comfortably tappable targets; visuals are unchanged from the dense treatments.
- [ ] M.2 At desktop width: every surface touched by the hit-box work renders pixel-identical to before (no hit-area leakage).
- [ ] M.3 The filter-pill and search-field clear glyphs remain easy to tap without crowding their neighbors.
- [ ] M.4 The two Affordance-Test restyles read correctly: the onboarding "Account type" group header is onSurface SemiBold (no longer link-blue), and the legal section tick is brass (no longer primary blue) — in both themes.
