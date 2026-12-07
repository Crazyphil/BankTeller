# account-overview Delta

## MODIFIED Requirements

### Requirement: Account overview dashboard

The SPA SHALL replace the welcome dashboard with an account overview as the post-login landing page. The overview SHALL render inside `BankTellerTheme` using `ScreenShell` with `BrandedTopBar` (brand logo, theme toggle, logout — unchanged) in the shell's fixed-top-bar scroll architecture (per the `design-system-theme` capability's ScreenShell and LedgerScrollbar requirements): the top bar stays anchored, and the content (dashboard title, hero, strip, cards) renders in the scrollable content zone with the overlay scrollbar active when the cards exceed the viewport height. The content SHALL consist of: the dashboard title ("Dashboard" — mirroring the tab bar entry, per the user ruling retiring the first-iteration "Welcome, {username}!" greeting text, whose username was the .env credential, not a user-meaningful name), a hero total balance in large tabular mono figures directly below the title, a quiet single-line metadata strip (the global sync line and an icon-button refresh control, both styled per the refresh affordance requirement's control treatment) beneath the total, and one account card per connected account. **The dashboard title renders as a unified screen title with the text "Dashboard"** (per the `design-system-theme` capability's heading classes and ScreenTitle component requirements): through the shared `ScreenTitle` component, Fraunces `headlineMedium` SemiBold, LEFT-aligned — the former centered "Welcome, {username}!" treatment is retired on both counts (user rulings: "unify everything" — no screen-title exceptions exist, no ceremony personalization; the title names the surface the user is on, mirroring the tab bar entry like Transactions and Settings). References to "the dashboard greeting" in other capabilities and the design language denote this element (the dashboard title). The dashboard SHALL read its data from `GET /api/accounts` and SHALL NOT call Enable Banking from the frontend. The dashboard SHALL be shown only after Enable Banking onboarding is complete; while onboarding is pending, invalid, or the application is not yet active, the SPA SHALL render the onboarding gate instead.

#### Scenario: Dashboard shows accounts and balances

- **WHEN** an authenticated user with connected accounts lands on the dashboard
- **THEN** the SPA displays the total balance, the metadata strip, and one card per account (bank, account name, masked IBAN, balance)

#### Scenario: Dashboard data comes from the server

- **WHEN** the dashboard renders
- **THEN** all account and balance data originates from `GET /api/accounts`; the frontend makes no Enable Banking calls

#### Scenario: Onboarding gate still takes precedence

- **WHEN** an authenticated user loads the app and onboarding is not complete
- **THEN** the SPA renders the onboarding gate instead of the account overview

#### Scenario: Long account lists scroll under the fixed header

- **WHEN** connected accounts exceed the viewport height
- **THEN** the content scrolls in the shell's content zone while the top bar stays anchored, and the overlay scrollbar appears during scrolling

#### Scenario: The dashboard title is a unified screen title

- **WHEN** the dashboard renders its title
- **THEN** it reads "Dashboard" (the tab-mirroring surface name, no personalization text) and renders through `ScreenTitle` — Fraunces `headlineMedium` SemiBold, left-aligned, announcing heading semantics — identical in treatment to the Transactions title and every other screen title
