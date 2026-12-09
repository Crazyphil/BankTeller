# Design

## Context

An independent consistency audit of DESIGN-LANGUAGE.md graded the document ~75% internally consistent (B−): **23 contradictions** (5 user-visible, 10 latent, 8 cosmetic), **15 stale/duplicate/drift findings**, **8 structure findings**, and **7 spec-coverage findings**. The recurring defect class: normative tables/diagrams were amended separately from the prose governing them, and the document drifted from a general design guide into an inventory of what exists — the inventory surface being exactly what cannot be kept in sync. Two research reports complete the evidence base: the 48dp mobile touch-target origin research (git archaeology + a classified sub-48dp inventory) and the designer's primary-token ruling.

Key origin facts (from the touch-target research): §9's 48dp line is founding-commit boilerplate citing Material's baseline, never a user/designer ruling; the dense tier was later explicitly ruled in (account-overview des-1: "the exemption's touch-target discipline lost to the layout cost") but declared its exemption only in §6.1.1's prose while §9 was never revisited, and its justification conflated three different numbers (WCAG 2.5.8 AA = 24×24 CSS px; WCAG 2.5.5 AAA = 44×44; Material = 48dp). The dashboard metadata strip already honors the mobile rule by design (DashboardScreen.kt:995-1029 branches at 480dp); the Settings connection card never got the branch — the rule was applied surface-by-surface exactly once.

## Rulings (user-ratified)

1. **Philosophy ruling (the restructure)**: the design language is a general guide for how to design the app, not a documentation of what exists. Per-screen enumerations and per-component inventories are generalized into reusable decision rules and patterns — never merely relocated. Component contracts stay only for reusable templates (WizardScaffold, DecisionBox, ScreenTitle, TopLevelPage, WaitingIndicator, etc.); one-off per-surface records dissolve into the owning capability specs.
2. **The Affordance Test for `primary`** (designer-ruled, user-ratified): primary is strictly an interactive affordance signal — if clicking/tapping the element performs an immediate action, toggles state, or navigates, primary is valid; otherwise forbidden (use onSurface / onSurfaceVariant / outline / brass). Treatments, **with their code consequences** (two shipped sites violate the ruling today and are restyled by tasks 1.9/1.10): form-group section headers → Inter titleSmall with an explicit **FontWeight.SemiBold** override in **onSurface** (the shipped titleSmall token is Medium — the override is deliberate, matching ScreenTitle's SemiBold-override pattern; a form-grammar element, explicitly NOT a member of the titleLarge section-header class); the legal section header's 2dp left tick → the ornament **brass** token (the structural-accent role — not the text-safe brassText; the letterhead treatment stays a documented public-family exception, and the legal section headers' Inter titleMedium + tick is enumerated as a heading-class non-member alongside the legal document title in the §2.2 consolidation); the Settings bank-connection account-list **"Show N more accounts" expander** keeps primary (it toggles expansion — a control, passing the test; this is the control the user's accordion ruling names — not the dashboard consent accordion, whose summary titles are brassText/danger and unaffected).
3. **Section-header class routing**: absorbed by ruling 2 — with primary retired from the two out-of-class treatments, their alignment is mechanical and no separate ruling remains.
4. **Mobile touch targets — Option A**: §9 keeps 48dp as the compact-width (<480dp) target for PRIMARY controls; dense data chrome keeps its dense footprints on every form factor with WCAG 2.5.8's 24×24 CSS-px floor (+ spacing/inline exceptions) as its conformance basis; the ~10 genuine primary controls gain a mobile-only expansion via one shared modifier; the two sub-floor clear glyphs (18/20dp) gain ≥24dp footprints; all citations corrected; the §6.1.1 Standard-tier 48×48 claim is reconciled with **verified** framework behavior — IconButton applies the platform minimum interactive size by default (the dense opt-out exists precisely because of it; the dashboard strip's mobile branch relies on it), while the shared ActionButton/QuietButton's compact hit target is verified and, where not already guaranteed, made explicit through the shared modifier (task 1.8), with the regression test asserting the outcome rather than the spec assuming it. Desktop is visually untouched.
5. **Tab-bar surface set**: doc-lags-reality; code and the app-navigation spec win (three tabs: Dashboard, Transactions, Settings).
6. **Process hygiene rule** (written into the document's own conventions): every table cell or diagram stating a type role, color token, or size must cite its owning section, and a prose change that contradicts a table must update the table in the same edit.

## Finding disposition (the complete audit checklist — every finding has a vehicle)

### Contradictions (C1–C23)

| ID | Disposition |
|---|---|
| C1 wordmark Inter/Fraunces | Discharged by the unified-screen-headings merge (the top-bar wordmark at Fraunces 18sp Medium; the larger login/legal lockups are Fraunces Normal — spec synced). |
| C2 wizard eyebrow | Doc fix (§5 diagram + §2.2 Fraunces role: the eyebrow is Inter labelSmall/brassText chrome) + the design-system-theme WizardScaffold delta (spec pinned displaySmall/brass). |
| C3 wizard title | Discharged by the merge (ScreenTitle). |
| C4 tab-bar surfaces | Doc fixes (§6.1.6, §6.2): three tabs, matching code and app-navigation/spec.md:11,49 — **plus the spec-side echo**: the design-system-theme Tab bar component requirement still pinned two tabs (visibility scope + scenario) and is MODIFIED in this change. |
| C5 48dp vs dense tier | Ruling 4 + the five spec deltas + doc citation corrections — the sweep includes §1's "*exempted* (e.g. §6.1.1's WCAG 2.5.8 inline-link/spacing arguments)" example (false once the verdict is *conforms*; replaced with a genuine exemption example such as the framework-blocked criteria) and a policy pointer in the §6.1.1 tier table (Inline Text XS / Inline Icon Action rows: compact PRIMARY controls in these tiers gain the 48dp hit area per §9; dense chrome keeps `Dp.Unspecified`). |
| C6 primary reservation | Ruling 2 (§3 rewritten around the Affordance Test; §4 Tier 2 → onSurface; §6.5 tick → brass). |
| C7 no-dimming vs tooltip scrim | Code-as-authoritative reconciliation (audit-proposed wording): §8.5's no-viewport-dimming rule gains a single named carve-out for the persistent diagnostic tooltip's reading-mode scrim (~20%, per §6.1.2); the general ban stands for everything else. No separate user ruling was taken — flagged for the full-set reviewer. |
| C8 BankAvatar shape | Doc fix: CircleShape; §2.4's 8dp-rounded exception covers logos only. |
| C9 inline icon tier 24 vs 28 | Doc fix: **split the row** — 28×28 general inline icon actions (the shipped tier) with the 24×24 per-field credential copy button as the documented exception (onboarding spec, SandboxCredentialsPanel.kt:524); the WCAG verdict's 24dp evidence rests on that exception. |
| C10 36dp dense input missing from the ladder | Doc fix: add the 36dp DenseTextField tier row. |
| C11 CropSignaledScroll scope | Doc fix: wraps wizard/dialog scrollables; legal pages and expanded Settings panels exempt per §6.1.4. |
| C12 em-dash separator rule vs its own copy | Doc fix: scope the middle-dot rule to metadata separators; the local-copy status line's em dash is copy and stays (code follows the copy). |
| C13 two competing future action slots | Doc fix: keep §6.1.9's top-right reservation; remove §6.2.2's competing claim (latent; no code impact). |
| C14 raw CircularProgressIndicator in the M3 table | Doc fix: remove the row (WaitingIndicator governs all indicators per §8.5.1). |
| C15 four wait tiers vs two step classes | Doc fix: the two step classes are a sub-classification of step transitions within the four-tier ladder, not a competing exhaustive taxonomy. |
| C16 §5 Back TextButton/OutlinedButton | Doc fix: QuietButton (the shipped component) — **and the §5 footer's mobile-stacking claim is corrected code-as-authoritative in the same sweep**: the shipped WizardScaffold renders one quiet-left/forward-right row on every viewport (WizardScaffold.kt:198–230, no width branch); the WizardScaffold spec delta drops the stacking clause accordingly. |
| C17 "three tiers" of form complexity | Doc fix: four (Tier 4 Info box exists). |
| C18 brass never-text vs large-display exception | Doc fix: scope to "never BODY text"; large display text (≥18.66px semibold / ≥24px regular) may use gold at ≥3:1 on bg/surface/surfaceContainer only. |
| C19 all-tokens ≥4.5:1 guarantee | Doc fix: the guarantee covers every token in its body-text role, with the C18 large-display exception. |
| C20 §9 rem/px-era values | Doc fix: rewrite the responsive table in dp/sp tokens (section gap space.lg = 24dp; the hero scale per Type.kt), **harmonizing the mobile boundary to <480dp** (the table's "≤480 dp" vs the policy/code's `<480dp`). |
| C21 static confirmations vs springConfirm | Doc fix now, surface later: scope §8.4's static rule to financial figures and confirmation READOUTS; the springConfirm press feedback on a future approval button is press feedback, not a figure animation. No approval surface exists today; the scoped wording prevents the contradiction from being inherited. |
| C22 "future navigation bars" | Doc fix: the bottom tab bar exists and fills the slot — **plus the spec-side echo**: the ScreenShell requirement's "reserved for future navigation bars" phrase is MODIFIED in this change (the slot hosts the tab bar). |
| C23 section-header class drift | Absorbed by rulings 2–3 (treatments recorded there). |
| C24 focus-brass vs primary focus (review-found) | Doc fix, code-as-authoritative: §4 Tier 1's "focus state: outline switches to brass" and the §6.1 table's "focus → brass outline" become **primary focus** — the shipped DenseTextField.kt:76 and M3's OutlinedTextField both focus in primary, and focus is an interactive state under the Affordance Test. |

### Stale/duplicate/drift (S1–S15)

| ID | Disposition |
|---|---|
| S1 "ceremony titles" | Discharged by the merge (removed from the Fraunces role). |
| S2 §12 dialogs count | Doc fix: three dialogs (remove-confirmation, missing-accounts, local-copy deletion). |
| S3 §12 "only CircularProgressIndicator exists" | Doc fix: WaitingIndicator exists; raw CPIs are forbidden. |
| S4 §12 "all copy is hardcoded inline" | Doc fix: scope to app-authored copy (M3 picker copy and number/date formats already localize). |
| S5 §13 migration plan | Removed as historical (every phase long executed). |
| S6 "3 escape-hatch wordings" | Removed (migration-era). |
| S7 "dashboard greeting" | Doc fix: the Dashboard screen title (the greeting is retired) — **sweeping every reference** (§6.1.1a, §6.1.6's "the dashboard greeting stays rendered above it"), plus the spec-side echo in the Tab bar component's import-step scenario (MODIFIED in this change). |
| S8 duplicate CropSignaledScroll rows | Doc fix: one row, carrying the D19 composition order and the §6.1.4 scope pointer. |
| S9 speculative "(to create)" components | Deleted (ResumeCard, TransferArrow, GuillochePattern — the document's own define-only-what-is-used rule), **including their stale references** (§9's mobile "Transfer route stacks vertically with 90°-rotated arrow" row and §11's "transfer arrow, guilloche" mention). |
| S10 §6.2 inventory omissions | Dissolved by the restructure: §6.2 becomes a template/pattern contract table, not an exhaustive inventory (philosophy ruling). |
| S11 "replaces hardcoded 16.dp" | Removed (migration residue). |
| S12 token-table omissions | Doc fix: add light surfaceContainerHigh #EDE9E0, surfaceContainerHighest #E5E0D5, onSurfaceVariant #5C584F; dark surfaceContainerHigh #38322A **and dark onSurfaceVariant #A8A398**. |
| S13 §9 rem values | With C20. |
| S14 currency-order rule | Doc fix: the alphabetical ISO-code ordering rule is written app-wide; the "per the dashboard hero's mixed-currency convention" delegation is retired (code already alphabetical post-merge). |
| S15 readingMaxWidth 640/600 | Discharged by the merge (600dp; doc and spec consistent). |

### Structure (T1–T8)

| ID | Disposition |
|---|---|
| T1 §6.1.1a lettered subsection | Dissolved by the restructure's renumbering. |
| T2 §6.1.10–§6.1.20 feature rules under "M3 Components in Use" | Generalized into reusable decision rules and re-homed out of the M3 inventory — all eleven: debit-color invariant, computability boundary, pinned filter deck, **Pending badge vocabulary** (→ the status-vocabulary rule), **End-of-stream ledger stamp** (→ the ledger stream-termination rule), upcoming horizon, running-balance projection, local-copy projection, **Jump-to-Today pill** (→ the scroll-affordance rule), wait-pattern boundary, tooltip justification, SANDBOX gating; surface application stays owned by transaction-overview and onboarding. |
| T3 §6.1.19 wrong cross-references | Doc fix: point to §6.1.2 (the metadata strip), twice. |
| T4 §6.1.10 dangling transaction-row reference | Doc fix: point to the ledger list-item contract (transaction-overview spec). |
| T5 §6.1.15 wrong pill-metrics reference | Doc fix: point to §6.1.8. |
| T6 "§8.5.1" heading style | Normalized to the sibling style. |
| T7 §8 "four motion principles" vs five subsections | Intro reworded (four motion principles plus the wait-state ladder). |
| T8 heading-class non-member rule stated three times | Consolidated to one normative statement in §2.2 with cross-references from §6.4/§6.5 — **and the non-member enumeration gains the legal section headers** (Inter titleMedium + the brass tick, the public document family's letterhead treatment), closing the third-treatment gap left by the branch's two-class rule. |

### Spec coverage (7 findings)

1. WizardScaffold eyebrow (design-system-theme/spec.md:236,241) → **MODIFIED delta** in this change.
2. Onboarding touch-target paragraphs (onboarding/spec.md:650,654 — mutually contradictory) → **MODIFIED delta**.
3. Connection-card actions (bank-connection-management/spec.md:49) → **ADDED delta** ("Connection actions on compact widths").
4. Transaction filter deck (transaction-overview/spec.md:22,54) → **ADDED delta** ("Primary transaction controls on compact widths").
5. WCAG 2.5.8 verdict (accessibility/spec.md:12–14 + the archived verdict) → **MODIFIED delta** + the superseding verdict recorded below.
6. Tab-bar surface set → **doc fixes + a MODIFIED delta**: app-navigation's requirement is already correct (verified app-navigation/spec.md:11,49), but the design-system-theme Tab bar component requirement still pinned two tabs (visibility scope + scenario) and the ScreenShell requirement carried the "reserved for future navigation bars" phrase — both MODIFIED in this change; the doc's two-tab claims are doc fixes.
7. design-system-theme wordmark spec (formerly Inter titleMedium) → **discharged by the unified-screen-headings archive** (verified spec.md:210,215 now pin Fraunces 18sp Medium). No delta.

Nothing is silently dropped; the only "wording now, surface later" item is C21, recorded above. `account-overview` needs no delta (the strip already conforms by design) — a verification-only task.

## WCAG 2.5.8 verdict (superseding record — per the accessibility capability's verdict-documentation duty, verdicts live in the establishing change's design record)

**WCAG 2.5.8 Target Size Minimum (AA): conforms.** Supersedes the *exempted* verdict in `openspec/changes/archive/2026-11-21-wcag-color-conformance/design.md:64`, which rested on the conflated "44×44dp, WCAG 2.5.8" citation. The archived record is not edited. Evidence: the criterion's floor is 24×24 CSS px. The 28dp and 36dp dense-tier targets exceed the floor; the 24dp copy buttons meet it exactly (no exception needed); the 18/20dp clear glyphs gain ≥24dp footprints under this change's tasks (spacing exception preserved); primary controls at <480dp gain 48dp hit boxes, far above the floor. **The `LedgerScrollbar` thumb** (a 4dp-wide custom pointer-drag target at rest) is covered by the criterion's **Equivalent exception**: the same function — scrolling — is available through the primary content-scroll gesture/wheel on the same view, which carries no pointer target; the thumb is an auxiliary affordance, recorded here so the conformance claim does not silently skip the one sub-floor drag target in the app.

## Touch-target implementation design

- **One shared modifier** in `ui/components` (working name `mobileTouchTarget()`): at <480dp it wraps/expands the control's hit area to ≥48×48dp while the dense visual renders unchanged inside; at ≥480dp it is a no-op. The form-factor branch follows the codebase's existing 480dp pattern (DashboardScreen.kt:995-1029); the expansion must not grow the visual row on desktop. Hit-area-without-visual-growth: a minimum-size clickable wrapper centering the dense visual.
- **Call sites**: SettingsScreen.kt — ConnectionFooter (Remove :1701, quiet Refresh authorization :1741, prominent Refresh authorization :1791), InlineDangerDelete (:1848), the compact drill back affordance (:540); TransactionsScreen.kt — FilterChipButton (:1511), the DenseTextField compact variant (ui/components/DenseTextField.kt:82), TodayPill (:2100), "Reset filters" (:892), "Try again" (:933), the active-filter pill clear (:1582) and search clear (:1098/:1202) to ≥24dp; the shared ActionButton/QuietButton for the standard tier's compact hit boxes (covers the wizard footer and dialog actions).
- **No per-site sizing branches** beyond the modifier's application; the account-overview strip's existing branch is the reference implementation and stays as-is. **Shared-button verification (task 1.8)**: IconButton applies the platform minimum interactive size by default (the dense opt-out exists because of it); the shared ActionButton/QuietButton's compact hit target is verified against the pinned CMP version first and, where not already guaranteed, made explicit through the shared modifier — the regression test asserts the ≥48dp outcome either way.

## Risks / trade-offs

- **The restructure is a large document edit.** Mitigation: the disposition table above is the exhaustive checklist; the apply session checks off every row; the full-set reviewer validates the table against the artifacts; the hygiene rule prevents recurrence.
- **Compact layouts grow on phones** (rows gain hit area). Accepted per Option A; desktop invariance is asserted by the regression test and the "Desktop … unchanged" scenarios.
- **ADDED (not MODIFIED) deltas for bank-connection-management / transaction-overview**: the existing requirements pin the dense VISUAL tier, not compact hit boxes — the new requirements specify previously-unspecified behavior without invalidating any existing scenario, and each states explicitly that the dense tier and its opt-out are unchanged. MODIFIED is used where existing normative text itself changes (WizardScaffold eyebrow, the onboarding contradiction, the accessibility scenario).
- **C7 and C18/C19 reconciliations were not separately user-ruled** — they follow the audit's code-as-authoritative proposals and are flagged here for the reviewer; if the reviewer or user disagrees, the doc wording changes, never the code.
