# Design

## Context

Three screen-level headings render three visual treatments (dashboard greeting: Fraunces headlineMedium centered Normal; Transactions title: Fraunces headlineMedium left Bold; Settings bank-connections header: Inter titleLarge). The design language §2.2 governs font families and M3 role mappings but defines no heading classes; the semantic layer is already unified (`screenHeading` modifier, `SemanticsContractTest`-enforced), but no shared visual component exists — each surface composes its own `Text`. The Settings case is a *different heading level* (a section header in its spec'd header-row pattern), not drift within the screen-title class; the genuine inconsistency is the two screen-title treatments.

## Goals / Non-Goals

**Goals:** one screen-title class with one treatment, rendered through one shared component; the class distinction to section headers written down as deliberate hierarchy.

**Non-Goals:** section-header restyling, body-text hierarchy, wizard eyebrow/one-liner chrome (they keep their treatments — they are chrome, not titles), any semantics change (the `screenHeading` contract is unchanged).

## Decisions

### D1 — Two heading classes, not one

Screen title (Fraunces `headlineMedium` 28sp Bold, left, `onBackground`, through `ScreenTitle`) vs. section header (Inter `titleLarge` 22sp in the established header-row pattern). The existing section-header treatment is correct hierarchy, so it is pinned as a class rather than eliminated — the defect was intra-class drift (two screen-title treatments), not the inter-class distinction. Alternative (one class for everything) rejected: it would flatten screen/section hierarchy and force a Fraunces restyle of working section headers.

### D2 — The screen-title treatment: Transactions' parameters, not a new invention

Fraunces `headlineMedium` Bold left matches the Transactions title — the newest surface, built closest to current design-language thinking — and Fraunces headline is §2.2's mapping for headlines. The dashboard's centered Normal greeting is retired (user ruling: unify everything, no ceremony exception); its centered container composition (hero centered beneath it) stays untouched — only the title's class treatment changes, and the hero's own composition is out of scope here. Weight: Bold, because a screen title is the strongest typographic element of a surface at 28sp and Normal-weight Fraunces at that size reads lighter than the Inter titleMedium density around it.

### D3 — One shared component, no styling parameters

`ScreenTitle(text)` composes the visual class AND the `screenHeading` semantics in one call. No styling parameters: the class is the contract; a title needing different styling is a class change, not a parameter. This is the consolidation pattern the project already applied to the dense text field (and `DecisionBox` before it): the drift was possible precisely because each surface hand-composed its title. The wizard's step titles route through the component inside `WizardScaffold` (the scaffold's `title` slot migrates; eyebrow/one-liner stay as-is — chrome, not titles).

### D4 — The wizard's primary color is retired for titles

The WizardScaffold spec currently pins its title to `headlineMedium` in `primary` (ink-navy). The unified class uses `onBackground` like every other screen title. The wizard title is a screen title in a full-page chrome-less surface; giving it the standard color removes the last per-surface color opinion. `primary` remains available to chrome elements (the progress indicator, buttons).

## Risks / Trade-offs

- [The dashboard loses its centered greeting; the composition reads more utilitarian] → user-ruled ("unify everything"); the hero below keeps its established centered composition, so the surface keeps its visual anchor.
- [`SemanticsContractTest` and surfaces' existing heading assertions may reference the old treatments] → the semantics contract is unchanged (still `screenHeading`); the test extends to assert `ScreenTitle` usage; visual assertions are updated in the same task.
- [Surfaces not enumerated (login headline, callback title, legal document titles) may hide divergent treatments] → resolved by user ruling: the login/callback headings are the **brand wordmark** (§6.4's lockup — chrome, not screen titles) and are scoped OUT of the class (their centered lockup and heading semantics are unchanged); the legal pages' document titles keep their `headlineLarge` letterhead treatment as the class's one documented exception (§6.5 — public letterhead surfaces; semantics unchanged). The DESIGN-LANGUAGE sections pinning these treatments (§5's wizard title primary, §6.4's lockups, §6.5's letterhead) are amended by task 1.2 so the doc matches the class system (the wizard §5 diagram's "Title (headlineMedium, primary)" annotation retires with D4; §6.4/§6.5 gain the scoping notes). The sandbox credentials screen's bank identity header (currently `headlineSmall` — a fourth divergent treatment) is classified as a screen title and migrates with the sweep.

## Migration Plan

Pure frontend change, one component + call-site migrations, no data or API impact. Rollback is trivial (component delegates are call-site-local).
