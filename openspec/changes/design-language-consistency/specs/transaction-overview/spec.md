## ADDED Requirements

### Requirement: Primary transaction controls on compact widths

The Transactions screen's primary controls SHALL honor the design-system-theme mobile touch targets requirement: at compact widths (<480dp), the filter deck's facet chips (Accounts/Date/Status) and its dense search input, the floating Today pill, and the state presentations' recovery actions ("Reset filters" on no-results, the load-failure "Try again") SHALL each render with a ≥48×48dp hit box while keeping their established visual treatments (the chips keep their dense visual height; the search field keeps its 36dp dense input visuals; the Today pill keeps its 32dp pill visuals). The bottom sheet's 48dp selection targets (per the pinned filter deck requirement) are unchanged — this requirement extends the same target to the controls that open it. Dense data chrome is exempt from the expansion on every form factor: the "Clear all" inline link, the active-filter pills' clear glyphs, and the search field's trailing clear affordance stay dense — but any clear glyph below the 24×24 CSS-px WCAG 2.5.8 floor (the 18dp pill clear, the 20dp search clear) SHALL gain a ≥24dp footprint with spacing satisfying the spacing exception. At ≥480dp nothing changes. The expansion SHALL come from the shared compact-width hit-box modifier, not per-site sizing branches.

#### Scenario: Filter deck primary controls expand on compact widths

- **WHEN** the filter deck renders at <480dp
- **THEN** each facet chip and the search input expose a ≥48dp hit box while rendering their established dense visuals, and filter selection still opens the bottom sheet with its 48dp selection targets

#### Scenario: Today pill and recovery actions expand

- **WHEN** the Today pill, the no-results "Reset filters" action, or the load-failure "Try again" action renders at <480dp
- **THEN** each exposes a ≥48dp hit box with its visual treatment unchanged

#### Scenario: Sub-floor clear glyphs gain compliant footprints

- **WHEN** an active-filter pill's clear glyph (18dp) or the search field's clear affordance (20dp) renders at any width
- **THEN** each exposes a ≥24dp footprint with spacing satisfying WCAG 2.5.8's spacing exception, while the "Clear all" inline link keeps its dense treatment

#### Scenario: Desktop filter deck is unchanged

- **WHEN** the Transactions screen renders at ≥480dp
- **THEN** every deck control, the Today pill, and the recovery actions keep their pre-policy hit boxes and visuals
