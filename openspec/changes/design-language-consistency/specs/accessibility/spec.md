## MODIFIED Requirements

### Requirement: WCAG 2.2 AA conformance target
The web application SHALL declare WCAG 2.2 (W3C, 2023) at conformance level AA as its accessibility conformance target. Every WCAG 2.2 AA success criterion covered by a conformance claim SHALL carry exactly one recorded verdict: *conforms*, *exempted*, or *inapplicable*. Verdicts SHALL live in the design record of the change that established them and be kept current as criteria gain applicability; criteria outside any claim's scope carry no verdict until work touches them. **Framework-blocked** is a recorded sub-case of *exempted*: a criterion whose letter cannot be met because the Compose web bridge does not project the required mechanism, recorded with the upstream evidence trail (issue numbers) and re-examined when the framework advances — a framework-blocked verdict SHALL list the specific upstream issues whose resolution would change it.

#### Scenario: Criterion with a documented exemption
- **WHEN** a WCAG 2.2 AA criterion is not met as written but a reasoned exemption exists (a criterion whose intent is met another way, or an exception WCAG itself grants under documented conditions)
- **THEN** the criterion's verdict is recorded as *exempted* with the exemption's reasoning, and no conformance claim is made beyond it

#### Scenario: Target-size verdict corrected on evidence
- **WHEN** WCAG 2.5.8 (Target Size Minimum, AA) is assessed against the actual criterion text (24×24 CSS px, with spacing and inline exceptions) and the current dense-control tier — 28dp/36dp targets exceed the floor, 24dp copy buttons meet it with the spacing exception, and sub-24dp clear glyphs gain compliant footprints per the design-system-theme mobile touch targets requirement
- **THEN** the criterion's verdict is recorded as *conforms* with the per-tier evidence, superseding the earlier blanket *exempted* verdict (which rested on the conflated "44×44dp, WCAG 2.5.8" citation), and the superseding verdict lives in this change's design record — the archived record that carried the old verdict is not edited

#### Scenario: Criterion inapplicable on the canvas architecture
- **WHEN** a WCAG 2.2 AA criterion depends on browser-native behavior the Compose-for-web canvas does not provide (e.g. text reflow under browser zoom, per the zoom-spike record)
- **THEN** the criterion's verdict is recorded as *inapplicable* with the supporting evidence, rather than left unanswered

#### Scenario: Framework-blocked criterion with upstream trail
- **WHEN** a criterion requires a mechanism the Compose web bridge does not project (e.g. keyboard tab traversal — no tabindex wiring, no DOM-focus sync)
- **THEN** the verdict is recorded as *exempted (framework-blocked)* naming the upstream issues (e.g. the Compose web keyboard/focus trail), and the record notes it is re-examined at each Compose Multiplatform upgrade
