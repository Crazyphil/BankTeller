## ADDED Requirements

### Requirement: Connection actions on compact widths

The Bank connections section's primary controls SHALL honor the design-system-theme mobile touch targets requirement: at compact widths (<480dp), the connection card's footer actions ("Refresh authorization" in both its quiet and prominent treatments, "Remove"), the per-account inline local-copy delete affordance, and the section's compact drill back affordance SHALL each render with a ≥48×48dp hit box while keeping their established visual treatments. The dense 28dp Inline Text XS visual tier and its minimum-touch-size opt-out are unchanged — the ≥48dp hit box is additional hit area around the dense visual, not a visual or tier change, and the desktop row-height invariant (the strip stays a single quiet line) is untouched. At ≥480dp nothing changes. The expansion SHALL come from the shared compact-width hit-box modifier, not per-site sizing branches.

#### Scenario: Connection card actions expand on compact widths

- **WHEN** a connection card renders at <480dp
- **THEN** "Refresh authorization", "Remove", and any inline local-copy delete affordance each expose a ≥48dp hit box while rendering their established 28dp dense visuals

#### Scenario: Compact drill back affordance expands

- **WHEN** the section's compact drill navigation renders its back affordance ("← Settings") at <480dp
- **THEN** the back affordance exposes a ≥48dp hit box with its visual treatment unchanged

#### Scenario: Desktop connection strip is unchanged

- **WHEN** a connection card renders at ≥480dp
- **THEN** the action strip keeps its single-line 28dp dense layout with no additional hit area
