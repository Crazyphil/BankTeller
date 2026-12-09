## MODIFIED Requirements

### Requirement: Sandbox credentials panel

In the sandbox environment, the wizard's AuthProgress step SHALL render a sandbox credentials panel for the selected bank when the bank's list entry carries sandbox users: a Tier 4 Info Box (per DESIGN-LANGUAGE §4 — OutlinedCard, surfaceContainer background, 1dp hairline outline, medium corner radius) with the eyebrow `SANDBOX TEST CREDENTIALS` (brassText, uppercase, labelSmall), the one-liner "Use these test credentials at the bank's login page." (bodySmall, onSurfaceVariant), and one key-value ledger row per credential field — Username, Password, and, when the selected user carries an OTP, One-time code with the helper "Enter when prompted for two-factor authentication." Values SHALL render in cleartext mono figures (public test dummies — masking adds no security) with a per-field copy button in the inline icon-action tier (DESIGN-LANGUAGE §6.1.1: 24×24dp footprint, 14dp copy icon, `shapes.small` bounded ripple, opt-out of the 48dp minimum interactive size via `LocalMinimumInteractiveComponentSize provides Dp.Unspecified` — the button never inflates the row beyond its natural text height; emerald check confirmation for ~1.5s, tooltip "Copied", both preserved at the smaller size); no copy-all action exists (bank portals have separate input fields). When the bank carries multiple sandbox users, a FilterChip row ("User 1", "User 2", …) SHALL switch the displayed user's values in place (default: the first user). The panel SHALL render only on the AuthProgress step (above the consent explainer) — the single point where credentials are consumed: the step's forward action redirects to the bank's login page, so an earlier placement would only shuffle layout while the user browses banks (banks differ in credential scheme — user count, OTP row, credential-less variant) — and SHALL persist across auth retries (alongside the failure panel). The panel footer SHALL carry the auto-open note (per the sandbox credentials popup route requirement) and, after a hairline divider, the link "View Enable Banking sandbox documentation ↗" (labelSmall, primary, 14dp OpenInNew icon, opens in a new tab). The documentation link and the "Pop out" affordance SHALL use the extra-small inline text-button treatment (DESIGN-LANGUAGE §6.1.1): 28dp container height, `labelSmall` typography, 14dp icon, `shapes.small`, trimmed content padding (8dp horizontal, 2dp vertical — the documentation link uses 0dp start padding so it aligns flush with the credential rows above the divider), and opt-out of the 48×48dp minimum interactive component size (`LocalMinimumInteractiveComponentSize provides Dp.Unspecified` — the visual bounds are the touch target). These two auxiliary affordances and the per-field copy buttons are dense data chrome (per the design-system-theme mobile touch targets requirement): their footprints apply on desktop and mobile alike, with conformance resting on WCAG 2.5.8 (Target Size Minimum, AA — 24×24 CSS px): the copy buttons meet the floor exactly and their trailing placement and row spacing satisfy the spacing exception, and the 28dp auxiliary links exceed the floor — no 44/48dp minimum binds dense chrome (44×44 is WCAG 2.5.5 AAA; Material's 48dp baseline binds primary controls only).

For whitelisted credential-less sandbox banks (per the bank listing endpoint's filter — banks that work in sandbox without credentials), the panel SHALL render the same box with the eyebrow `SANDBOX ACCESS` and the copy "This bank does not require test credentials. Follow the prompts on the bank's sandbox page to approve access." plus the same documentation link — the user never wonders whether the panel failed to load. A bank carrying a `sandbox` field with an EMPTY users list SHALL render this same credential-less variant (the filter keeps it — the field is present — but there are no credentials to show; the variant closes the only hole in the never-a-seemingly-broken-panel invariant). The credential-less variant suppresses the auto-open note and the "Pop out" affordance (per the sandbox credentials popup route requirement) — there are no credentials to keep visible across the redirect.

The sandbox bank list SHALL present itself honestly: a quiet orientation line above the search reads "Showing N banks available for sandbox testing." (live count from the loaded list, never hard-coded; "Found N matching sandbox banks." while searching), the search-first interaction is retained, and no grouping is introduced (the sandbox list SHALL NOT diverge structurally from the production list). At mobile widths (<480dp) each credential row stacks its label above the value + copy affordance; the copy affordance keeps its 24×24dp dense footprint (the dense-chrome rule above governs on every form factor — the stacked layout preserves the row spacing the spacing exception rests on).

#### Scenario: Panel renders for a bank with credentials
- **WHEN** a sandbox user advances to the AuthProgress step for a bank whose list entry carries sandbox users
- **THEN** the credentials panel renders above the consent explainer, with one cleartext mono row per field and a per-field copy button

#### Scenario: Multiple sandbox users switch in place
- **WHEN** the selected bank carries more than one sandbox user
- **THEN** a FilterChip row switches the displayed user's credential values in place, defaulting to the first user

#### Scenario: OTP field renders when present
- **WHEN** the selected sandbox user carries an OTP value
- **THEN** the panel renders the One-time code row with its two-factor helper text

#### Scenario: Credential-less bank gets the access variant
- **WHEN** a sandbox user advances to the AuthProgress step for a whitelisted credential-less bank (no sandbox users)
- **THEN** the panel renders the `SANDBOX ACCESS` variant with the no-credentials copy and the documentation link — never an absent or seemingly-broken panel

#### Scenario: Panel persists across an auth retry
- **WHEN** an authorization attempt fails and the AuthProgress failure panel renders
- **THEN** the credentials panel remains visible alongside it

#### Scenario: Copy affordance stays dense on mobile
- **WHEN** the credentials panel renders at <480dp
- **THEN** each credential row stacks its label above the value + copy affordance, and the copy button keeps its 24×24dp footprint with the row spacing satisfying WCAG 2.5.8's spacing exception — no 44/48dp inflation of dense chrome
