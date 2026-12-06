# design-system-theme Delta

## ADDED Requirements

### Requirement: Heading classes

The design system SHALL define exactly two heading classes, and every heading in the app SHALL belong to one of them or be a documented non-member — leaving no slot for per-surface improvisation (user ruling, post-implementation: three screen-level headings had three visual treatments because the design language governed font families but defined no heading classes):

1. **Screen title** — the primary title of a screen or autonomous surface (dashboard title — "Dashboard", mirroring the tab entry — Transactions, Settings screen title, wizard step titles, the sandbox credentials screen's bank identity header): Fraunces via `headlineMedium` (28sp), `FontWeight.SemiBold` (user ruling, review pass: Bold read too heavy — the letters lost legibility; SemiBold is one step down the Fraunces weight axis, keeping the title's dominance while restoring letter clarity — the weight is pinned by the class, so the change applies to every screen title uniformly), **left-aligned**, `onBackground`, the leading element of the surface's content flow, followed by the surface's established spacing (`Dimens.md` to the next block). No screen title is centered; the dashboard's former centered "Welcome, {username}!" greeting is unified into this class as the title "Dashboard" (user ruling: "unify everything" — no ceremony exceptions exist among member surfaces' alignment treatments; the separately documented size exception below is not an alignment ceremony). All CLASS-MEMBER screen titles render through the shared `ScreenTitle` component. Non-members per user ruling: the login/callback brand wordmark (§6.4's lockup — chrome, not a title) and the legal pages' `headlineLarge` letterhead exception (§6.5) are scoped out; see the ScreenTitle component requirement.
2. **Section header** — the header row of a section inside a surface (Settings' "Bank connections" with its action strip, future sections): Inter via `titleLarge` (22sp, Normal weight) in its established header-row pattern (title + trailing actions in one row) — a distinct class by design (hierarchy between a screen and its sections), not drift; the class is now pinned so the distinction is deliberate and documented.

A heading SHALL NOT mix classes (a section header never takes Fraunces, a class-member screen title never takes Inter), and no third heading class exists.

#### Scenario: Screen titles render identically across surfaces

- **WHEN** the dashboard, the Transactions screen, and a wizard step each render their primary title
- **THEN** all three render the same class treatment — Fraunces `headlineMedium` SemiBold, left-aligned, through the `ScreenTitle` component — differing only in their text

#### Scenario: Section headers stay in their own class

- **WHEN** the Settings bank-connections header renders
- **THEN** it renders the section-header class (Inter `titleLarge`, its header-row pattern) — the class distinction from screen titles is visible hierarchy, not inconsistency

### Requirement: ScreenTitle component

The system SHALL provide a shared `ScreenTitle` composable in `ui/components` as the single visual composer for the screen-title class: it applies the heading-class treatment (Fraunces `headlineMedium`, SemiBold, left-aligned, `onBackground` — SemiBold per the user's review-pass weight ruling, amending the original Bold pin) AND the established `screenHeading` semantics (per the `semantic-ui-primitives` capability's screen-headings requirement) in one place, so a surface cannot render a semantically-correct but visually divergent title or vice versa. Surfaces SHALL render their class-member screen titles through `ScreenTitle` (no direct `Text` compositions for class-member screen titles). The component takes the title string (and no styling parameters — the class is the contract; a title needing different styling is a class change, not a parameter).

**Explicit non-members of the class** (user rulings): (a) the login and callback surfaces' "BankTeller" heading is the **brand wordmark** (§6.4's lockup — brand chrome that carries heading semantics, not a screen title): it keeps its centered lockup treatment and is enumerated out of the class; (b) the legal pages' document titles keep their Fraunces `headlineLarge` letterhead treatment (§6.5) as the class's ONE documented exception — public letterhead surfaces — a SIZE exception within the class's domain, not a routing member: their existing `screenHeading` semantics and direct composition are unchanged (they do not render through `ScreenTitle`, which has no styling parameters; the exception is documented precisely so the class's routing rule is not read to cover them); (c) the sandbox credentials screen's bank identity header is a **screen title** of that surface and migrates into the class (it currently renders `headlineSmall` — a fourth divergent treatment the original finding's generalization catches).

#### Scenario: A screen title through the component

- **WHEN** a surface renders `ScreenTitle("Transactions")`
- **THEN** the title renders in the unified treatment and announces as a heading (`screenHeading` semantics) — both layers from the one call

### Requirement: Standardized page structure for top-level surfaces

Every top-level surface (dashboard, Transactions, Settings) SHALL compose its content zone through ONE standard page scaffold — the same inset contract for the title block and content: the title sits at the same top and leading offsets on every tab surface (user ruling, review pass: switching between dashboard and Transactions visibly shifted the title — each surface hand-composed its own padding and spacer stack; the page structure itself was never standardized, the same disease as the heading drift). The scaffold pins: the content-zone padding (`Dimens.screenPadding` horizontal, `Dimens.md` top inset before the title) and the title-to-content spacing (`Dimens.md`), identical across surfaces — implemented as a shared composable (e.g., a `ScreenScaffold`-level content wrapper or an equivalent pinned inset contract in `ScreenShell`'s scrolled zone), so a surface cannot hand-compose a divergent inset. Surfaces with confined compositions (the wizard overlay, login, legal) keep their established layouts — the standard governs the top-level tab surfaces. Settings composes with the master-detail structure: the identical-offsets guarantee holds between the dashboard and Transactions (the full-width content surfaces); the Settings title renders within the master-detail's panel geometry and follows the panel's established title contract, with the same screenPadding horizontal inset and top inset as the standard (the leading offset is the panel's, not the viewport's, in the expanded two-pane layout).

#### Scenario: Titles align across tab switches

- **WHEN** the user switches between the dashboard and the Transactions tab
- **THEN** the two titles sit at identical top and leading offsets — no visible shift of the title block between surfaces

### Requirement: Currency figure ordering

Every multi-currency figure stack (the dashboard hero's per-currency subtotals, the Transactions running-balance header figures) SHALL order its rows alphabetically by ISO currency code (user ruling, review pass: the two surfaces showed the same totals with different currencies first — the dashboard sorted EUR-first, the Transactions running balance alphabetically; two conventions for the same figures). The alphabetical order is the single app-wide convention; the dashboard's EUR-first rule is retired. (The ordering requirement lives HERE deliberately — it governs every multi-currency figure stack app-wide, including the `account-overview` capability's hero subtotals and the `transaction-overview` running-balance figures, rather than being scattered into each surface's composition requirement.)

#### Scenario: Both surfaces show the same order

- **WHEN** the dashboard hero and the Transactions running-balance header render the same mixed-currency set
- **THEN** both stacks list the currencies in identical alphabetical order — same figures, same sequence, no surface-specific ordering

## MODIFIED Requirements

### Requirement: Typography definitions

The system SHALL define an M3 `Typography` in `ui/theme/Type.kt` with `fontFamily` overrides mapping Fraunces Variable to `displayLarge`–`displaySmall` and `headlineLarge`–`headlineSmall`, and Inter Variable to `bodyLarge`–`bodySmall`, `labelLarge`–`labelSmall`, and `titleLarge`–`titleSmall`. JetBrains Mono SHALL be available as a `FontFamily` constant for use as an explicit `fontFamily` override at financial-figure call sites. All fonts SHALL be bundled as WOFF2 files in `composeResources/font/`. The typography scale defines families and roles; the heading classes requirement defines which class of heading uses which role — typography alone does not determine a heading's treatment.

#### Scenario: Display and headline styles use Fraunces

- **WHEN** the `Typography` is constructed
- **THEN** `displayLarge`, `displayMedium`, `displaySmall`, `headlineLarge`, `headlineMedium`, and `headlineSmall` each have `fontFamily` set to the Fraunces Variable family

#### Scenario: Body, label, and title styles use Inter

- **WHEN** the `Typography` is constructed
- **THEN** `bodyLarge`, `bodyMedium`, `bodySmall`, `labelLarge`, `labelMedium`, `labelSmall`, `titleLarge`, `titleMedium`, and `titleSmall` each have `fontFamily` set to the Inter family

#### Scenario: JetBrains Mono is available for financial figures

- **WHEN** a composable needs to render a financial figure
- **THEN** the `jetBrainsMonoFamily` `FontFamily` constant is available for explicit `fontFamily = jetBrainsMonoFamily` assignment

### Requirement: WizardScaffold component

The system SHALL provide a `WizardScaffold` composable in `ui/components/WizardScaffold.kt` that implements the wizard shell from `DESIGN-LANGUAGE.md` §5. It SHALL accept: `eyebrow: String` (displaySmall, brass, uppercase), `title: String` (renders through `ScreenTitle` — the screen-title class per the heading classes requirement), `oneLiner: String?` (bodyMedium, 70% opacity), `currentStep: Int`, `totalSteps: Int`, `onBack: (() -> Unit)?` (null hides back button), `backLabel: String` (default "Back"), `forwardContent: @Composable () -> Unit` (primary action), and `content: @Composable ColumnScope.() -> Unit` (step content). **The wizard's step title renders through the shared `ScreenTitle` component** (per the ScreenTitle component requirement — the screen-title heading class, Fraunces `headlineMedium` SemiBold left-aligned; the wizard's former headlineMedium-primary treatment is retired into the class; the eyebrow and one-liner are chrome, not titles, and keep their established treatments). The footer SHALL be quiet-back (TextButton/OutlinedButton, left-aligned) / loud-forward (primary Button, right-aligned). On mobile (<480dp), footer buttons SHALL stack full-width with forward on top.

#### Scenario: WizardScaffold renders eyebrow, title, and one-liner

- **WHEN** `WizardScaffold` is composed with `eyebrow = "STEP 2 OF 5"`, `title = "Connect Bank"`, `oneLiner = "Select your bank from the list"`
- **THEN** the eyebrow is displayed in brass uppercase displaySmall, the title through `ScreenTitle` in the unified screen-title class, and the one-liner in bodyMedium at 70% opacity

#### Scenario: Back button hidden on first step

- **WHEN** `WizardScaffold` is composed with `onBack = null`
- **THEN** no back button is shown in the footer

#### Scenario: Back button shown with custom label

- **WHEN** `WizardScaffold` is composed with `onBack = { /* navigate */ }` and `backLabel = "Back to bank selection"`
- **THEN** a quiet back button with the label "Back to bank selection" is shown left-aligned in the footer

#### Scenario: Forward action is loud and right-aligned

- **WHEN** `WizardScaffold` is composed with `forwardContent` containing a primary `Button`
- **THEN** the forward action is right-aligned in the footer and visually prominent
