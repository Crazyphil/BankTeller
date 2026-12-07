# app-navigation Delta

## MODIFIED Requirements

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
