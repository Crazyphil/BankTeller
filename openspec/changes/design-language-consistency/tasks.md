# Tasks

## 1. design-system-theme — document repair and the global policy

- [ ] 1.1 Restructure DESIGN-LANGUAGE.md per the philosophy ruling: generalize §6.1.10–§6.1.20's eleven feature rules into reusable decision rules (never mere relocation); remove §13 (migration history); delete the "(to create)" speculative components (ResumeCard, TransferArrow, GuillochePattern); prune §6.2 to reusable template/pattern contracts; consolidate the heading-class non-member rule to one normative statement with cross-references; renumber the dissolved §6.1.1a.
- [ ] 1.2 Apply the contradiction and stale-finding doc fixes per design.md's disposition table (C2, C4, C7–C20, C22, C23; S2–S4, S6–S14; T3–T7) — the table is the exhaustive checklist; every row must land or carry a recorded reason.
- [ ] 1.3 Write the Affordance Test into §3 (primary = interactive affordance signal only), amend §4 Tier 2 form-group headers to titleSmall SemiBold onSurface, and move §6.5's legal section tick from primary to brass; record why the accordion's primary is correct.
- [ ] 1.4 Write the two-class mobile touch-target policy into §9 (48dp compact target for primary controls; dense chrome on every form factor under WCAG 2.5.8's 24×24 floor with spacing/inline exceptions); correct the citations in §6.1.1/§6.1.2 (2.5.8 AA = 24×24 CSS px; 2.5.5 AAA = 44×44; Material = 48dp) and make the Standard-tier 48×48 claim true via the shared buttons' compact hit boxes (task 1.8).
- [ ] 1.5 Write the process hygiene rule into the document's conventions: every table cell/diagram stating a type role, color token, or size cites its owning section, and prose changes that contradict a table update the table in the same edit.
- [ ] 1.6 Write the alphabetical ISO-code currency-ordering rule app-wide and retire the "per the dashboard hero's mixed-currency convention" delegation.
- [ ] 1.7 Fix the wizard eyebrow in the §5 diagram and the §2.2 Fraunces role: Inter labelSmall/brassText uppercase chrome, matching the shipped code and the WizardScaffold spec delta.
- [ ] 1.8 Implement the shared compact-width hit-box modifier in `ui/components` (≥48dp hit area at <480dp, no-op at ≥480dp, dense visuals unchanged) and apply it to the shared ActionButton/QuietButton so the standard tier's compact targets are real (wizard footer, dialog actions).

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

- [ ] 6.1 Add a regression assertion for the primary controls' compact minimum hit boxes and desktop invariance (JVM/UI test, following the wcag-color-conformance test pattern); include the ≥24dp clear-glyph floors.
- [ ] 6.2 Run the color-contrast and semantics contract suites — green.
- [ ] 6.3 Verify the account-overview metadata strip still honors its expanded mobile targets after the system-level rule lands (agent-driven; no spec delta — account-overview/spec.md:222 already requires it).
- [ ] 6.4 Run the container browser tests (`:app:web:containerWasmJsBrowserTest`) and `:server:test`.
- [ ] 6.5 `openspec validate design-language-consistency` — clean.

## Manual verification

The document repair is agent-reviewed only (user ruling — no manual surface to test there). For the visible half:

- [ ] M.1 At a phone-width viewport (<480dp): the Settings connection card's actions, the compact back affordance, the Transactions facet chips/search/Today pill/recovery actions, and the wizard footer actions all have comfortably tappable targets; visuals are unchanged from the dense treatments.
- [ ] M.2 At desktop width: every touched surface renders pixel-identical to before (no hit-area leakage).
- [ ] M.3 The filter-pill and search-field clear glyphs remain easy to tap without crowding their neighbors.
