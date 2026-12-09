## ADDED Requirements

### Requirement: Mobile touch targets

The system SHALL enforce a two-class touch-target policy (user ruling, Option A — completing the mobile expansion the dashboard metadata strip started). **Primary controls** — navigation affordances (including the Settings compact drill back affordance), form submission and dialog actions, destructive actions, consent-recovery actions, primary filter entry, and recovery calls-to-action — SHALL render with a minimum 48×48dp hit box at compact widths (<480dp) while keeping their established visual treatments: the hit area grows, not the visual (a 28dp dense action keeps its 28dp visual bounds inside the 48dp hit area, per Material Design's minimum touch-target baseline). At ≥480dp no target sizes change. **Dense data chrome** — inline text links, per-field copy buttons, banner dismissals, in-row auxiliary actions — keeps its dense footprints (the 28dp/24dp tiers) on EVERY form factor: its conformance basis is WCAG 2.5.8 (Target Size Minimum, AA: 24×24 CSS px, with its spacing and inline exceptions), not an exemption from a larger minimum. Any target below the 24×24 CSS-px floor (e.g. the 18/20dp clear glyphs in the transaction filter deck) SHALL gain a compliant footprint (≥24dp, with spacing satisfying the exception). The policy SHALL be implemented through one shared compact-width hit-box modifier in `ui/components`, never per-site hand-rolled sizing branches. Citation correction (normative): WCAG 2.5.8 AA = 24×24 CSS px; WCAG 2.5.5 AAA = 44×44; Material Design's baseline = 48dp — the design document's earlier "44×44dp mobile touch-target rule (WCAG 2.5.8)" conflated all three and is corrected wherever it appears.

#### Scenario: Primary controls expand on compact widths

- **WHEN** a primary control (e.g. a connection card action, the compact drill back affordance, a facet chip, the Today pill, a recovery action, a shared primary button) renders at <480dp
- **THEN** its hit box is at least 48×48dp while its visual treatment is identical to its established dense/standard rendering

#### Scenario: Dense data chrome stays dense on every form factor

- **WHEN** dense data chrome (an inline text link, a per-field copy button, a banner dismissal, an in-row auxiliary action) renders at any width
- **THEN** it keeps its dense tier footprint, with conformance resting on WCAG 2.5.8's 24×24 CSS-px floor and its spacing/inline exceptions — never on an exemption from a 44/48dp minimum

#### Scenario: Sub-floor targets gain compliant footprints

- **WHEN** a target measures below 24×24 CSS px (e.g. an 18dp filter-pill clear glyph or a 20dp search-field clear glyph)
- **THEN** it gains a ≥24dp footprint with spacing satisfying WCAG 2.5.8's spacing exception before the surface ships

#### Scenario: Desktop rendering is unchanged

- **WHEN** any control renders at ≥480dp
- **THEN** its hit box and visual treatment are identical to the pre-policy rendering — the compact expansion never leaks onto desktop

## MODIFIED Requirements

### Requirement: WizardScaffold component

The system SHALL provide a `WizardScaffold` composable in `ui/components/WizardScaffold.kt` that implements the wizard shell from `DESIGN-LANGUAGE.md` §5. It SHALL accept: `eyebrow: String` (labelSmall, brassText, uppercase — wizard chrome, not a heading-class member; superseding the displaySmall/brass pin, which contradicted both the shipped code and the document's own "brass is never body text" rule — brassText is the text-safe brass token), `title: String` (renders through `ScreenTitle` — the screen-title class per the heading classes requirement), `oneLiner: String?` (bodyMedium, 70% opacity), `currentStep: Int`, `totalSteps: Int`, `onBack: (() -> Unit)?` (null hides back button), `backLabel: String` (default "Back"), `forwardContent: @Composable () -> Unit` (primary action), and `content: @Composable ColumnScope.() -> Unit` (step content). **The wizard's step title renders through the shared `ScreenTitle` component** (per the ScreenTitle component requirement — the screen-title heading class, Fraunces `headlineMedium` SemiBold left-aligned; the wizard's former headlineMedium-primary treatment is retired into the class; the eyebrow and one-liner are chrome, not titles). The footer SHALL be quiet-back (TextButton/OutlinedButton, left-aligned) / loud-forward (primary Button, right-aligned). On mobile (<480dp), footer buttons SHALL stack full-width with forward on top and render with ≥48dp hit targets (per the mobile touch targets requirement — the standard tier's 48dp minimum is enforced through the shared button components' compact hit boxes, not assumed from the framework: Compose's `Button` applies no minimum interactive size by itself).

#### Scenario: WizardScaffold renders eyebrow, title, and one-liner

- **WHEN** `WizardScaffold` is composed with `eyebrow = "STEP 2 OF 5"`, `title = "Connect Bank"`, `oneLiner = "Select your bank from the list"`
- **THEN** the eyebrow is displayed in brassText uppercase labelSmall, the title through `ScreenTitle` in the unified screen-title class, and the one-liner in bodyMedium at 70% opacity

#### Scenario: Back button hidden on first step

- **WHEN** `WizardScaffold` is composed with `onBack = null`
- **THEN** no back button is shown in the footer

#### Scenario: Back button shown with custom label

- **WHEN** `WizardScaffold` is composed with `onBack = { /* navigate */ }` and `backLabel = "Back to bank selection"`
- **THEN** a quiet back button with the label "Back to bank selection" is shown left-aligned in the footer

#### Scenario: Forward action is loud and right-aligned

- **WHEN** `WizardScaffold` is composed with `forwardContent` containing a primary `Button`
- **THEN** the forward action is right-aligned in the footer and visually prominent

#### Scenario: Footer actions meet the compact touch target

- **WHEN** `WizardScaffold` renders at <480dp
- **THEN** the stacked full-width footer actions each render with ≥48dp hit boxes while keeping their established visual treatments
