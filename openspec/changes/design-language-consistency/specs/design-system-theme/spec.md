## ADDED Requirements

### Requirement: Mobile touch targets

The system SHALL enforce a two-class touch-target policy (user ruling, Option A — completing the mobile expansion the dashboard metadata strip started). **Primary controls** — navigation affordances (including the Settings compact drill back affordance), form submission and dialog actions, destructive actions, consent-recovery actions, the global balance-sync refresh control (per the account-overview refresh affordance's expanded-mobile-target requirement), primary filter entry, and recovery calls-to-action — SHALL render with a minimum 48×48dp hit box at compact widths (<480dp) while keeping their established visual treatments: the hit area grows, not the visual (a 28dp dense action keeps its 28dp visual bounds inside the 48dp hit area, per Material Design's minimum touch-target baseline). At ≥480dp no target sizes change. **Dense data chrome** — inline text links, per-field copy buttons, banner dismissals, in-row auxiliary actions — keeps its dense footprints (the 28dp/24dp tiers) on EVERY form factor: its conformance basis is WCAG 2.5.8 (Target Size Minimum, AA: 24×24 CSS px, with its spacing and inline exceptions), not an exemption from a larger minimum. Any target below the 24×24 CSS-px floor (e.g. the 18/20dp clear glyphs in the transaction filter deck) SHALL gain a compliant footprint (≥24dp, with spacing satisfying the exception). The policy SHALL be implemented through one shared compact-width hit-box modifier in `ui/components`, never per-site hand-rolled sizing branches. Citation correction (normative): WCAG 2.5.8 AA = 24×24 CSS px; WCAG 2.5.5 AAA = 44×44; Material Design's baseline = 48dp — the design document's earlier "44×44dp mobile touch-target rule (WCAG 2.5.8)" conflated all three and is corrected wherever it appears.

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

The system SHALL provide a `WizardScaffold` composable in `ui/components/WizardScaffold.kt` that implements the wizard shell from `DESIGN-LANGUAGE.md` §5. It SHALL accept: `eyebrow: String` (labelSmall, brassText, uppercase — wizard chrome, not a heading-class member; superseding the displaySmall/brass pin, which contradicted both the shipped code and the document's own "brass is never body text" rule — brassText is the text-safe brass token), `title: String` (renders through `ScreenTitle` — the screen-title class per the heading classes requirement), `oneLiner: String?` (bodyMedium, 70% opacity), `currentStep: Int`, `totalSteps: Int`, `onBack: (() -> Unit)?` (null hides back button), `backLabel: String` (default "Back"), `forwardContent: @Composable () -> Unit` (primary action), and `content: @Composable ColumnScope.() -> Unit` (step content). **The wizard's step title renders through the shared `ScreenTitle` component** (per the ScreenTitle component requirement — the screen-title heading class, Fraunces `headlineMedium` SemiBold left-aligned; the wizard's former headlineMedium-primary treatment is retired into the class; the eyebrow and one-liner are chrome, not titles). The footer SHALL be quiet-back (TextButton/OutlinedButton, left-aligned) / loud-forward (primary Button, right-aligned) at every width — no stacking variant (the shipped scaffold renders one quiet-left/forward-right row on every viewport; the former mobile-stacking clause is corrected code-as-authoritative). On mobile (<480dp) the footer actions SHALL render with ≥48dp hit targets (per the mobile touch targets requirement — the standard tier's compact hit target is guaranteed through the shared button components and asserted by the regression test, not assumed from framework defaults).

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
- **THEN** the footer actions each render with ≥48dp hit boxes while keeping their established visual treatments and the quiet-back-left / loud-forward-right arrangement

### Requirement: ScreenShell layout component

The existing requirement is modified: the `ScreenShell` composable SHALL structure the screen into three vertical zones — a fixed `topBar` zone rendered outside the scrollable container (the top bar never scrolls with content; solid `background` color), a content zone occupying the remaining vertical space (`weight(1f)`) that scrolls when `scrollable` is true (the parameter's default flips from `false` to `true` — bespoke centered screens — the cold-start splash, login, callback, and sandbox-credentials screens — pass `false` explicitly; wizard screens also pass `false` (the `WizardScaffold` manages its own three-zone scroll per the WizardScaffold three-zone layout requirement). Screens that pass `scrollable = false` never render the shell divider — their dividers are their own), and an optional fixed `bottomBar: (@Composable () -> Unit)? = null` slot at the bottom outside the scrollable container, hosting the top-level tab bar (per the tab bar component requirement — the slot is filled, no longer reserved for future navigation). When the content is scrolled past offset 0, the shell SHALL render a 1dp crop-signal hairline divider beneath the top bar — the shared theme-aware hairline tone (`LocalBankTellerColors.hairline`: light `#E6E0D4`, dark `rgba(240,237,229,.12)` — superseding this requirement's original `outline`-at-8% tone, which was imperceptible on the light surfaces) — positioned per the 2dp detachment gap (per the CropSignaledScroll component requirement's gap clause and DESIGN-LANGUAGE §6.1.4): the hairline renders 2dp INTO the top-bar zone's bottom edge, the content zone's clip plane stays at the zone boundary, and the 2dp empty band between hairline and clip prevents cropped content from touching the hairline (the signal-vs-structure disambiguation — a flush hairline lets a cropped card's side borders terminate against it and Gestalt closure binds them into the card's own border); at offset 0 no divider renders (no elevation shadows; the gap is an overlay offset — at rest nothing stays, no content padding is added). The divider keys on the content zone's scroll offset; internal scrollables embedded in the content (e.g. a screen's own list) do not affect it. Screens whose only overflow is an internal virtualized list MAY pass `scrollable = false` and manage their own scroll and scrollbar. All other behavior (fillMaxSize, safeContentPadding, horizontal centering, `widthIn(max = maxWidth)`, `verticalArrangement`) is unchanged.

#### Scenario: Fixed top bar during content scroll
- **WHEN** the dashboard's account cards exceed the viewport height and the user scrolls
- **THEN** the BrandedTopBar stays anchored at the top while the content scrolls beneath it, and the 1dp hairline divider renders 2dp into the top-bar zone's bottom edge — a 2dp empty band separates it from the content's clip plane

#### Scenario: Seamless boundary at rest
- **WHEN** the content is at scroll offset 0
- **THEN** no divider renders beneath the top bar and no offset or padding is added — the boundary is seamless

#### Scenario: Bottom bar slot renders outside the scroll
- **WHEN** a caller provides a `bottomBar` composable
- **THEN** it renders fixed at the bottom of the shell, never scrolled by the content zone

### Requirement: Tab bar component
The SPA SHALL gain a hand-rolled top-level navigation bar rendered in `ScreenShell`'s reserved `bottomBar` slot: a unified centered bottom bar bounded to the content max-width (720dp) — NOT a viewport-edge navigation rail and NOT reactive between bar/rail forms (one form, all viewports, because the bar is bounded to the centered content column, not the viewport). Styling follows the ledger aesthetic: ~52dp height, transparent/`surface` container, **borderless at rest** — the bar's crop hairline renders ONLY while the scrollable content is cropped beneath the bar (the content zone's `canScrollForward` — content extends below the fold), dissolving when the end is reached, positioned per the 2dp detachment gap (the same treatment as the shell's top-bar divider, per the ScreenShell layout component modification and DESIGN-LANGUAGE §6.1.4): 2dp INTO the bottom-bar zone's top edge, with a 2dp empty band between the hairline and the content's clip plane — the hairline never touches cropped content; the hairline uses the shared theme-aware tone. A permanent hairline on fixed chrome is decoration, not a signal, and SHALL NOT render (the bar never crops content at rest, so it renders no hairline at rest). Outlined Material icons, active tab = `primary` text with a discrete 2dp brass hairline indicator beneath the tab, inactive = `onSurfaceVariant` at 85% (composited `#747068` on `bg` — raised from 60% per the all-tokens contrast guarantee: the 60% label measured 2.71:1 on `bg` and fails 4.5:1; inactive tabs are interactive navigation, not disabled components, so the inactive-component exemption does not apply; the active tab's `primary` label + brass indicator already carry the hierarchy, so the inactive label need not be dimmed as far — user ruling), Inter `labelSmall` labels. Each tab item SHALL declare `Role.Tab` with its `Selected` state and the label text as its name (per the `semantic-ui-primitives` capability's tab semantics requirement — the visual brass indicator is redundant with, not a substitute for, the declared state). The implementation SHALL NOT use `NavigationSuiteScaffold` (alpha-only at the pinned Compose Multiplatform line) or any alpha dependency — the bar is hand-rolled. Visibility scope: the tab bar renders on top-level authenticated screens only (Dashboard, **Transactions**, Settings) — the wizard, login, onboarding gate, callback, and public/legal screens remain chrome-free (the wizard's mid-flow steps are conceptually a full-page overlay with its own autonomous three-zone layout). **The wizard's import step is NOT a bar-suppressing state** (user ruling, post-navigation): the import run is server-side and disconnect-safe — a backgroundable process — so the step renders confined to the dashboard's content zone with the tab bar VISIBLE (the user may edit settings or connect another bank while an import runs; the step keeps rendering in the dashboard zone on tab-away and return). The zero-account notice likewise renders confined to the content zone and persists as a composed pending decision — tabbing away does not dismiss it and no silent auto-continue runs (the decision is rare and consequential; the standing empty state carries the information only after the user acts on the notice). The mid-flow wizard steps (bank selection, linking progress, auth progress) remain full-page chrome-free overlays — the autonomous wizard is a different surface. The dashboard's standing empty state renders in the content zone with the bar visible (no suppression — it is a state of the dashboard, not an overlay).

#### Scenario: Tab bar renders on top-level authenticated screens
- **WHEN** the user is on the dashboard, the Transactions screen, or the settings screen
- **THEN** the tab bar renders in the shell's bottom bar slot, bounded to the 720dp content column, with the active tab marked by the brass hairline indicator

#### Scenario: Chrome-free surfaces stay chrome-free
- **WHEN** the user is in the wizard, on login, on the onboarding gate, or on a public/legal screen
- **THEN** no tab bar renders

#### Scenario: One form across viewports
- **WHEN** the viewport width changes
- **THEN** the tab bar keeps the centered bottom-bar form (no rail transformation) — it is bounded to the content column, not the viewport

#### Scenario: Crop-signal hairline appears only while content is cropped
- **WHEN** the tab bar renders with the content zone at rest (no content below the fold)
- **THEN** the bar is borderless — no hairline; and **WHEN** the content zone scrolls with content extending beneath the bar (`canScrollForward`)
- **THEN** the 1dp theme-aware hairline renders on the bar's top edge, dissolving again when the scroll end is reached — never permanent

#### Scenario: Import step confines to the content zone, navigation stays live
- **WHEN** the initial import runs (or fails, or the zero-account notice pends) while the user is on the dashboard
- **THEN** the step renders inside the dashboard's content zone — beneath the Dashboard screen title, which stays rendered (the zone remains the user's dashboard, not a blank overlay; the retired "Welcome" greeting's former reference is corrected to the unified screen title) — and the tab bar remains visible and functional: the user can switch to Settings, connect another bank, and return to the step still rendering in the zone (the zero-account notice still pending, never auto-continued). The in-flight wait uses the plain centered `WaitingIndicator.Zone` composition (no card/DecisionBox frame — framing an ambient wait as a semantic container is a tier-escalation error, §8.5); the failure state persists its retry/"Continue to dashboard" choice in the zone (a tab switch never auto-transitions it into the degraded presentation — the explicit diagnostic and the choice stay until the user acts); the failure's quiet action label reads "Continue to dashboard" (aligned with the zero-account notice footer, naming the destination now that the dashboard shell is present)

#### Scenario: Inactive tab label is readable, hierarchy preserved
- **WHEN** the tab bar renders with one active and one inactive tab in light theme
- **THEN** the inactive label's composited color on the bar's background meets 4.5:1 (85% `onSurfaceVariant` = `#747068`, 4.64:1 on `bg`) while the active tab's `primary` label and brass indicator still read as the dominant hierarchy

#### Scenario: Tab semantics declared alongside visuals
- **WHEN** the tab bar renders
- **THEN** each tab item's semantics node carries `Role.Tab`, its label as name, and the `Selected` state matching the active tab — machine-readable without visual inspection (per the `semantic-ui-primitives` capability; contract-tested in the Compose tree). *Layer note (implementation-verified): node role/state projection to the DOM is 1.13-gated — at 1.12.x the bridge projects the tab as `role="button"` with its name (OnClick forces the button role) and no `aria-selected`; the declaration is the app-side truth, the DOM projection re-examines at the 1.13 upgrade per the verdict policy*
