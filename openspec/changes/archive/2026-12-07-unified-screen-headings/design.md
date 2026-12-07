# Design

## Context

Three screen-level headings render three visual treatments (dashboard greeting: Fraunces headlineMedium centered Normal; Transactions title: Fraunces headlineMedium left Bold; Settings bank-connections header: Inter titleLarge). The design language §2.2 governs font families and M3 role mappings but defines no heading classes; the semantic layer is already unified (`screenHeading` modifier, `SemanticsContractTest`-enforced), but no shared visual component exists — each surface composes its own `Text`. The Settings case is a *different heading level* (a section header in its spec'd header-row pattern), not drift within the screen-title class; the genuine inconsistency is the two screen-title treatments. Additionally, the dashboard's title text "Welcome, {username}!" is a first-iteration remnant (it predates the account overview; the username is the `.env` credential, not a user-meaningful name).

## Goals / Non-Goals

**Goals:** one screen-title class with one treatment, rendered through one shared component; the class distinction to section headers written down as deliberate hierarchy; the dashboard title text becomes "Dashboard" (mirroring the tab entry).

**Non-Goals:** section-header restyling, body-text hierarchy, wizard eyebrow/one-liner chrome (they keep their treatments — they are chrome, not titles), the hero's own composition beneath the dashboard title, any semantics change (the `screenHeading` contract is unchanged).

## Decisions

### D1 — Two heading classes, not one

Screen title (Fraunces `headlineMedium` 28sp Bold — later ruled SemiBold per D7 — left, `onBackground`, through `ScreenTitle`) vs. section header (Inter `titleLarge` 22sp in the established header-row pattern). The existing section-header treatment is correct hierarchy, so it is pinned as a class rather than eliminated — the defect was intra-class drift (two screen-title treatments), not the inter-class distinction. Alternative (one class for everything) rejected: it would flatten screen/section hierarchy and force a Fraunces restyle of working section headers.

### D2 — The screen-title treatment: Transactions' parameters, not a new invention

Fraunces `headlineMedium` Bold left matches the Transactions title — the newest surface, built closest to current design-language thinking — and Fraunces headline is §2.2's mapping for headlines. The dashboard's centered Normal "Welcome, {username}!" greeting is retired on both counts (user rulings: unify everything, no ceremony exception; and the title text becomes "Dashboard", mirroring the tab entry — the personalization used the .env credential, a first-iteration remnant); its centered container composition (hero centered beneath it) stays untouched — only the title's class treatment and text change, and the hero's own composition is out of scope here. Weight: Bold, because a screen title is the strongest typographic element of a surface at 28sp and Normal-weight Fraunces at that size reads lighter than the Inter titleMedium density around it. (Superseded by D7's review-pass ruling: SemiBold — the Bold letterforms read heavy and lost legibility; the dominance argument stands, the weight one step down the same axis.)

### D3 — One shared component, no styling parameters

`ScreenTitle(text)` composes the visual class AND the `screenHeading` semantics in one call. No styling parameters: the class is the contract; a title needing different styling is a class change, not a parameter. This is the consolidation pattern the project already applied to the dense text field (and `DecisionBox` before it): the drift was possible precisely because each surface hand-composed its title. The wizard's step titles route through the component inside `WizardScaffold` (the scaffold's `title` slot migrates; eyebrow/one-liner stay as-is — chrome, not titles).

### D4 — The wizard's primary color is retired for titles

The WizardScaffold spec currently pins its title to `headlineMedium` in `primary` (ink-navy). The unified class uses `onBackground` like every other screen title. The wizard title is a screen title in a full-page chrome-less surface; giving it the standard color removes the last per-surface color opinion. `primary` remains available to chrome elements (the progress indicator, buttons).

### D5 — Two documented non-members (user rulings)

The login/callback surfaces' "BankTeller" heading is the **brand wordmark** (§6.4's lockup) — brand chrome carrying heading semantics, not a screen title: it keeps its centered lockup and is enumerated out of the class. The legal pages' document titles keep their Fraunces `headlineLarge` letterhead treatment (§6.5) as the class's ONE documented size exception — public letterhead surfaces, a size exception within the class's domain but not a routing member (their direct `screenHeading` compositions are preserved; `ScreenTitle` has no styling parameters and cannot express headlineLarge). The sandbox credentials screen's bank identity header, by contrast, IS a screen title (currently `headlineSmall` — a fourth divergent treatment) and migrates into the class.

### D6 — Standardized page structure (review-pass ruling)

The title shift on tab switch exposed the same disease as the heading drift: each surface hand-composes its padding/spacer stack. The cure is the same consolidation pattern: a pinned inset contract (screenPadding horizontal, one shared top inset, Dimens.md title-to-content) implemented as one shared scaffold piece — surfaces cannot hand-compose a divergent inset. Alternative (per-surface fixes) rejected: it re-patches symptoms while leaving the mechanism that produced the drift.

### D7 — SemiBold and alphabetical currency order (review-pass rulings)

The weight: Fraunces Bold at 28sp read heavy — letters lost legibility; SemiBold (600) is one step down the same axis, uniform via the class. The currency order: alphabetical by ISO code as the single app-wide convention — the EUR-first rule was a dashboard-local opinion that produced cross-surface disagreement on identical figures; alphabetical is derivation-free (no privileged currency) and matches the already-shipped Transactions behavior.

### D8 — Banned platform-generic font constants (review-pass ruling)

The transactions amounts rendered in the default sans font because they used `FontFamily.Monospace` — Compose's platform generic, which wasmJs resolves to SansSerif (no real generic-mono mapping in the browser target). The ruling: the platform-generic constants (`Monospace`/`SansSerif`/`Serif`) are banned in this codebase; every font reference goes through the bundled families in `Fonts.kt` (`jetBrainsMonoFamily()`, `interFamily()`, `frauncesFamily()`), which resolve identically on every target. The transactions sites migrate to `jetBrainsMonoFamily()` + `tnum` tabular figures per §2.2 — the rule that was always intended; the generic was the implementing agent's reachable-but-wrong shortcut, and the ban removes the trap for the next surface. Reviewer findings folded in: the third generic site is the end-of-stream stamp (a count — mono per §6.1.13, tnum immaterial), and the drawer renders no Amount row today (the amount lived only in the copy-export string) — the fix ADDS the rendered row, giving the drawer its primary figure in the mono treatment.

### D9 — The wordmark is Fraunces everywhere (review-pass ruling)

The "BankTeller" wordmark rendered in two fonts: Fraunces on every public lockup (login, legal letterhead, splash, callback) but Inter in the BrandedTopBar — the code followed §6.4's placement-table row (`titleMedium`), which contradicts the assets rule one section above it ("the wordmark renders as Compose Text in Fraunces"). The assets rule is the intended general contract; the table row was the defect. The fix pins the top bar's wordmark to Fraunces at the titleMedium scale (16sp, Medium via the titleMedium style copy), completing the lockup-size ramp (48dp→28sp, 32dp→24sp, 24dp→16sp) — one brand, one typeface, three scales. The table row is amended to match, so the design language stops contradicting itself.

### D10 — Public-page alignment (designer-ruled, user-ratified)

Two amendments to the Sovereign Letterhead family, preserving its concept (the designer's ruling: public legal pages stay chrome-free standalone documents — app chrome on unauthenticated pages implies sessions that don't exist; cohesion happens at the token level, not the chrome level): (a) the public ThemeToggleOverlay anchors to the centered 720dp column's right edge on desktop — the viewport-corner anchor (§10) left the toggle floating far right of where the app's BrandedTopBar toggle ever sits, inconsistent within the toggle's own treatment; login and legal share the overlay and change together, <720dp keeps today's behavior. (b) readingMaxWidth 640→600dp: the typographic sweet spot (Inter bodyLarge, 62–68 characters per line) and a decisive 60dp inset that reads as a deliberate letterhead sheet — the user's finding was that the 640dp value's 80dp delta read as drift when switching surfaces; Option C (720dp container with a sticky 180dp section rail) is the parked upgrade path for future complex legal structures.

### D11 — Variable-font default instances are load-bearing (review-pass ruling)

The wordmark's B bar vanished at 16sp because the bundled Fraunces variable font defaults its wght axis to 900 — Black, the upstream display cut (canonical Google Fraunces shares this default; it is intentional upstream, hostile in-app). The wasm text stack renders a variable font's DEFAULT instance when weight coordinates are not applied (verified: FreeType renders of wght 100–900 are pixel-identical), so all small Fraunces text rendered Black, whose B middle bar is 0.27px at 16sp — sub-pixel, gone. The static pages survived on size alone (0.6–0.7px at 24–28sp). The fix re-defaults the axis to 400 (fontTools instancer keeps the axis, sets the default; the fix is verified by rendering — the new default's B shows its bar at 16px), and the design language gains the general rule: bundled variable fonts MUST carry sane default instances, because the default is what renders on any un-coordinated path — a weight ruling (like 3.5's SemiBold) is only as real as the coordinate application behind it. (Superseded twice within the session, both supersessions preserving the mechanism this ruling established: first the default moved 400→500 — the Medium wordmark's composed weight, so the un-coordinated fallback and the ruling agree; second and decisively, Fonts.kt now registers every family entry with EXPLICIT wght variation coordinates via Compose's Font(..., variationSettings) — the coordinates apply at the raster, so the default-instance mechanism no longer governs composed styles at all, only genuinely un-coordinated paths. The opsz axis was also instanced OUT at 14 — the stack rendered the axis MAX (144, the display cut whose B bar is a sub-pixel wedge in every weight), so the text-cut outlines are baked and no opsz behavior remains to go wrong. As-built: wght axis 100/500/900, no opsz axis.)

### D12 — The chrome wordmark steps up to 18sp (designer-ruled, user-ratified)

D11's re-defaulting was necessary but not sufficient: the physical finding (the agent's honest report — weight cannot fix a 1px stroke) demanded size, letterform, or acceptance. The designer rejected acceptance (a collapsing waist-bar reads as a rendering bug in high-craft financial software) and Inter-for-chrome (brand continuity: the top-bar wordmark is the shell's logotype anchor, not a UI label), endorsing 18sp on three converging arguments: the rasterization threshold (the bar renders solid at 18sp — verified by rendering), the optical pairing with the 24dp coin mark (16sp read slightly undersized and weak beside it), and the restored ramp proportion (24dp→18sp = 1.33, matching 32dp→24sp — the former 16sp step was the outlier at 1.5). The ruling carries -0.01em letterspacing as logotype micro-typography; the utility controls keep their smaller scales, making the wordmark the shell's dedicated logotype anchor. (Weight amendment, user-ruled on the 18sp SemiBold build: Medium — SemiBold read bolder than every other wordmark (the login/legal lockups compose Normal), and at 18sp the B's middle bar stays solid at Medium (verified by rendering — two solid rows, stronger than the 24sp Normal letterhead's own single-row bar), so the size ruling buys the weight reduction.)

## Risks / Trade-offs

- [The dashboard loses its centered greeting and its personalization; the composition reads more utilitarian] → user-ruled ("unify everything" + the "Dashboard" title text): the title names the surface like every other screen, the hero below keeps its established centered composition, so the surface keeps its visual anchor; "greeting" references elsewhere in specs and the design language denote this element (the dashboard title).
- [`SemanticsContractTest` and surfaces' existing heading assertions may reference the old treatments] → the semantics contract is unchanged (still `screenHeading`); the test extends to assert `ScreenTitle` usage; visual assertions are updated in the same task.
- [Surfaces not enumerated may hide divergent treatments] → resolved by user ruling (D5): the wordmark and the legal letterhead are scoped out; the DESIGN-LANGUAGE sections pinning these treatments (§5's wizard title primary, §6.4's lockups, §6.5's letterhead) are amended by task 1.2 so the doc matches the class system. The sandbox credentials screen's bank identity header is classified as a screen title and migrates with the sweep.

## Migration Plan

Pure frontend change, one component + call-site migrations, no data or API impact. Rollback is trivial (component delegates are call-site-local).
