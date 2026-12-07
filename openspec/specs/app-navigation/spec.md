# app-navigation Specification

## Purpose

None

## Requirements

### Requirement: Top-level navigation structure

The SPA SHALL introduce top-level navigation between authenticated feature screens via a tab bar (per the `design-system-theme` capability's tab bar component requirement) rendered on the dashboard, **the Transactions screen**, and the settings screen. Navigation state SHALL remain enum-based (`Screen` values switched via `when` in `App.kt`) — no routing library, no back stack, no navigation component dependency. Tab switches are client-side state changes with no page reload and no server round-trip. The wizard's MID-FLOW steps remain a full-page chrome-free overlay entered from any surface (the dashboard empty-state trigger, the bank connections section, the consent notices) and exits back to its origin surface; the wizard's initial-import step (in-flight, failed, and the zero-account notice) is NOT a bar-suppressing state — it renders confined inside the dashboard's content zone with the tab bar visible (per the design-system-theme capability's tab bar component requirement: the import run is backgroundable, the user may edit settings or connect another bank mid-import, and the zero-account notice persists as a composed pending decision — no auto-continue on tab-away). Public routes (`/privacy`, `/terms`, `/enable-banking-callback`), the login flow, and the onboarding gate are unchanged and remain chrome-free.

#### Scenario: Tab switch is client-side

- **WHEN** the user selects any tab bar entry (dashboard, Transactions, settings)
- **THEN** the SPA switches screens client-side with no page reload and no server round-trip

#### Scenario: Mid-flow wizard steps remain full-page overlays

- **WHEN** a wizard mid-flow step is open from any surface
- **THEN** it renders as a full-page chrome-free overlay; the tab bar is not rendered

#### Scenario: Import step keeps navigation live

- **WHEN** the wizard's initial-import step is in flight, failed, or showing the zero-account notice
- **THEN** it renders confined inside the dashboard's content zone with the tab bar visible and functional — the user may switch tabs mid-import and the step persists

### Requirement: Settings surface

The SPA SHALL gain a Settings top-level screen (a tab bar entry) hosting configuration sections in the master-detail layout (per the `design-system-theme` capability's settings master-detail layout requirement). The initial section set SHALL be exactly one: Bank connections (per the `bank-connection-management` capability). Future sections (notification preferences, auth configuration) SHALL slot into the section navigation without restructuring the screen or its layout. The settings screen itself SHALL fetch no data beyond what its sections require. **The Settings surface's screen title and the Transactions screen's title follow the unified screen-title class** (per the `design-system-theme` capability's heading classes requirement — Fraunces `headlineMedium` SemiBold, left-aligned, through `ScreenTitle`); the sections' header rows remain the section-header class with their established pattern (the class distinction is deliberate hierarchy, not inconsistency).

#### Scenario: Settings renders the bank connections section

- **WHEN** the user opens the Settings tab
- **THEN** the section navigation lists Bank connections and the detail panel renders the bank connections section (the only section in the initial set)

#### Scenario: Section selection is stable across viewports

- **WHEN** the user selects a section on an expanded viewport and then resizes to compact (or vice versa)
- **THEN** the selected section is preserved and the layout re-renders in the corresponding two-pane or drill form

#### Scenario: Section headers remain section headers

- **WHEN** the Settings screen renders its bank-connections section
- **THEN** the section's header row keeps the section-header class (Inter `titleLarge` + action strip) — unified screen titles change the screen-title class only

### Requirement: Transactions tab entry

The tab bar's fixed entry list SHALL grow from two to three entries, in order: Dashboard, **Transactions** (`Icons.AutoMirrored.Outlined.ReceiptLong` — the RTL-correct form of the glyph), Settings — the daily mental model: overview first, ledger auditing second, configuration third. The entry renders and behaves identically to its siblings (label, icon, active state with the 2dp brass hairline indicator, selected semantics per the design system's tab bar component). Navigation to the Transactions screen stays client-side enum-based state (`Screen` values switched via `when` in `App.kt`) — no routing library, no back stack, no server round-trip. The tab bar continues to render only on the top-level authenticated surfaces (dashboard, Transactions, settings, per the modified requirement above); transient surfaces (wizard, login, gate, callback, legal) remain chrome-free.

#### Scenario: Tab entry navigates to the Transactions screen

- **WHEN** the user selects the Transactions tab on the dashboard or settings screen
- **THEN** the SPA switches to the Transactions screen client-side, with the tab bar indicating the selection, and no page reload occurs

#### Scenario: Tab bar stays chrome-free on transient surfaces

- **WHEN** the wizard overlay is open from any surface
- **THEN** the tab bar is not rendered, including for the new entry
