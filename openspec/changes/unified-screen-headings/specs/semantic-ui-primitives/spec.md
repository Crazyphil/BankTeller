# semantic-ui-primitives Delta

## MODIFIED Requirements

### Requirement: Screen headings

Screen titles SHALL declare heading semantics (`SemanticsProperties.Heading`), so the tree exposes document structure (WCAG 1.3.1, 2.4.6). Each screen's primary title (the login headline — the brand wordmark, semantics unchanged, a documented class non-member — wizard titles, dashboard greeting, section headers) SHALL be a heading node. The heading is the existing visual title gaining semantics — no new visuals. Class-member screen titles SHALL render through the shared `ScreenTitle` component (per the `design-system-theme` capability's ScreenTitle component requirement), which composes the `screenHeading` semantics and the unified visual heading-class treatment (per the heading classes requirement) in one call — a surface cannot announce a heading while rendering a divergent visual treatment, and cannot render the unified treatment without announcing (user ruling, post-implementation: the semantic layer was unified while three surfaces rendered three visual heading treatments; the component closes the gap by construction).

#### Scenario: Wizard title exposes structure

- **WHEN** a wizard step renders its title ("Connect your bank")
- **THEN** the title's semantics node carries heading semantics, letting screen-reader users jump between steps' titles

#### Scenario: Screen titles announce and render through one component

- **WHEN** a screen renders its primary title through `ScreenTitle`
- **THEN** the title exposes heading semantics (WCAG 1.3.1, 2.4.6) AND renders the unified visual treatment — both from the single component

#### Scenario: No direct screen-title compositions

- **WHEN** a surface needs a screen title that is a CLASS MEMBER
- **THEN** it composes `ScreenTitle` — a direct `Text` with `screenHeading` for a class-member screen title is a contract violation caught in review (the semantics-only path and the visual-only path each bypass one of the two layers; the documented non-members — the login/callback brand wordmark and the legal letterhead exception — keep their direct compositions by ruling)
