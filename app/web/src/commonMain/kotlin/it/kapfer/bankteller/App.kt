package it.kapfer.bankteller

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import it.kapfer.bankteller.onboarding.OnboardingScreen
import it.kapfer.bankteller.ui.components.DiagnosticTooltipDim
import it.kapfer.bankteller.ui.components.LocalActionBusy
import it.kapfer.bankteller.ui.components.LoadingSplash
import it.kapfer.bankteller.ui.components.observeTouchInput
import it.kapfer.bankteller.ui.theme.BankTellerTheme
/**
 * Root composable for the BankTeller SPA.
 *
 * Architecture (design decisions D8, D3, D4):
 * - Three views: [LoginScreen], [OnboardingScreen], and [DashboardScreen].
 * - State-based navigation via [Screen] enum — no navigation library needed.
 * - Authenticated users land on either onboarding or the dashboard depending on
 *   the Enable Banking registration status (checked via [AppViewModel.checkAuth]).
 * - Session checking happens once at startup via [AppViewModel.checkAuth].
 * - httpOnly cookies are handled automatically by the browser (same-origin deployment).
 *
 * Public routes (design decision D14):
 * - `/privacy`, `/terms`, and `/enable-banking-callback` are rendered directly
 *   by the SPA, bypassing the auth gate entirely.
 * - Early-return when `getCurrentPathname()` matches one of these routes.
 * - `/sandbox-credentials` (task 8.6, design D18): the sandbox-credentials
 *   popup — the only public route making an API call (session-cookie
 *   GET /api/aspsps); a 401 renders the popup's in-window error, never a
 *   login redirect.
 */
@Composable
fun App() {
    // Public routes bypass the auth gate (design D14, tasks 7.10–7.13).
    // Render the composable for the matching path and return — skip
    // checkAuth() and session-cookie logic.
    when (getCurrentPathname()) {
        "/privacy" -> { BankTellerTheme { PrivacyScreen() }; return }
        "/terms" -> { BankTellerTheme { TermsScreen() }; return }
        "/enable-banking-callback" -> { BankTellerTheme { CallbackScreen() }; return }
        "/sandbox-credentials" -> { BankTellerTheme { SandboxCredentialsScreen() }; return }
    }

    // Auth-gated flow (existing)
    val viewModel = remember { AppViewModel() }

    // Check session on initial composition (task 6.4 – session-aware routing).
    LaunchedEffect(Unit) {
        viewModel.checkAuth()
    }

    BankTellerTheme {
        // Single source of truth for the global "one action at a time" busy
        // state (design D1/D3): every ActionButton app-wide disables while any
        // server request is in flight.
        CompositionLocalProvider(
            LocalActionBusy provides (viewModel.isLoading || viewModel.linkStatusChecking),
        ) {
            // Touch-input observation (task 6.5) on the ANCESTOR box: a
            // parent is always in the hit-test chain, so this sees every
            // pointer event (a stacked sibling overlay would not — the
            // two 8.x regressions). Initial pass, never consumes.
            Box(Modifier.fillMaxSize().observeTouchInput()) {
                // Touch-input detection (task 6.5): observation lives on the
                // ancestor box above — see observeTouchInput.
                when (viewModel.currentScreen) {
                    Screen.Loading -> LoadingSplash()
                    Screen.Login -> LoginScreen(viewModel)
                    Screen.Onboarding -> OnboardingScreen(viewModel)
                    Screen.Dashboard -> DashboardScreen(viewModel)
                    Screen.Transactions -> TransactionsScreen(viewModel)
                    // Settings (bank-connection-management D2/D3): the second
                    // authenticated top-level surface — reachable only via the
                    // client-side tab bar (the resolver never routes here), and
                    // chrome-sharing with the dashboard through the same shell.
                    Screen.Settings -> SettingsScreen(viewModel)
                }
                // Touch dim for persistent diagnostic tooltips (task 6.5,
                // spec: sync-error-presentation): rendered above the interface,
                // below the tooltip popup (popups own the top layer). Only
                // composed while visible (AnimatedVisibility), so it never
                // blocks clicks when no tooltip is open.
                DiagnosticTooltipDim()
            }
        }
    }
}
