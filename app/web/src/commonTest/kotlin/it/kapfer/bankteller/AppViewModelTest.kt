package it.kapfer.bankteller

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import it.kapfer.bankteller.onboarding.WizardFlowIdentity
import it.kapfer.bankteller.onboarding.authProgressSandboxGatingActive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * State-machine tests for [AppViewModel] — the onboarding flow's gate logic.
 *
 * These tests cover the ViewModel state transitions that drive the rendered
 * SPA screens (tasks 8.5-SPA and 8.10-SPA at the state-machine level; rendered
 * Compose UI inspection remains manual because the repo has no Compose UI
 * test harness for KMP js/wasmJs targets).
 *
 * Uses a fake [ApiClient] that records calls and returns canned results,
 * eliminating network dependencies. `viewModelScope` is driven via
 * [StandardTestDispatcher] set on `Dispatchers.Main` so `runTest { }` controls
 * execution ordering deterministically.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    /** Realistic epoch base for the virtual clock (arbitrary, fixed). */
    private val VIRTUAL_CLOCK_EPOCH_MILLIS = 1_700_000_000_000L
    private lateinit var fakeApi: FakeApiClient
    private lateinit var vm: AppViewModel

    /**
     * SCHEDULER-VIRTUAL clock for the watchdog (review finding, 5.2): the
     * ViewModel's `now` seam reads the test scheduler's virtual time, so
     * `advanceTimeBy` moves the watchdog's world and `delay`-armed liveness
     * chains terminate under `runTest` (a wall clock never advances in
     * virtual time — the self-rescheduling chains looped forever and hung
     * the browser suite).
     */
    private fun virtualNow(): Long =
        testDispatcher.scheduler.currentTime + VIRTUAL_CLOCK_EPOCH_MILLIS

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        // The session-expiry latch and the watchdog clock/TTL persist to the
        // browser's real localStorage (these commonTest cases run in the Karma
        // browser). Clear them so one test's state can never leak into the next.
        localStorageRemove(AppViewModel.SESSION_EXPIRED_MARKER_KEY)
        localStorageRemove(AppViewModel.LAST_ACTIVITY_KEY)
        localStorageRemove(AppViewModel.TTL_KEY)
        fakeApi = FakeApiClient(now = ::virtualNow)
        vm = AppViewModel(apiClient = fakeApi, now = ::virtualNow)
        // TEST CIRCUIT BREAKER (review finding, 5.2): the production watchdog
        // reschedules itself indefinitely — under the virtual scheduler that
        // chain would loop forever and hang `advanceUntilIdle`. Cap the
        // self-rescheduling budget for every test so all chains terminate.
        vm.sessionLivenessEvaluationBudget = 32
    }

    @AfterTest
    fun tearDown() {
        // Cancel any viewModelScope coroutines (e.g. wait-poll loops) so they
        // don't outlive the test and keep Karma's browser alive indefinitely.
        // viewModelScope coroutines don't auto-cancel between test cases.
        vm.dispose()
        Dispatchers.resetMain()
        // Leave no latched marker or clock/TTL behind for the next browser-test page.
        localStorageRemove(AppViewModel.SESSION_EXPIRED_MARKER_KEY)
        localStorageRemove(AppViewModel.LAST_ACTIVITY_KEY)
        localStorageRemove(AppViewModel.TTL_KEY)
    }

    // ---------------------------------------------------------------
    // Auth gate → onboarding gate (task 7.2, 7.8)
    // ---------------------------------------------------------------

    @Test
    fun checkAuth_whenUnauthenticated_showsLogin() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Unauthenticated
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Login, vm.currentScreen)
        assertFalse(vm.isAuthenticated)
    }

    @Test
    fun checkAuth_whenAuthenticatedAndNotConfigured_showsOnboardingEmailEntry() = runTest(testDispatcher) {
        // Transitional flag gate (no route in the state response): EB not
        // configured → EmailEntry.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = false)
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isAuthenticated)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
    }

    @Test
    fun checkAuth_whenAuthenticatedAndConfiguredAndActive_showsDashboard() = runTest(testDispatcher) {
        // Transitional flag gate: appState active + authorized → Dashboard.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun checkAuth_whenAuthenticatedAndConfiguredButInactive_routesToRegistrationReview() = runTest(testDispatcher) {
        // Transitional flag gate: appState=deleted → RegistrationReview.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
    }

    @Test
    fun checkAuth_whenAuthenticatedAndConfiguredButActiveAbsent_routesToBankSelection() = runTest(testDispatcher) {
        // Transitional flag gate: appState=null (unknown — CP failure) →
        // whitelist/eb_sessions routing → bank selection as safe default.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true)
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun checkAuth_whenStateCallFails_fallsBackToDashboard() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = null // state endpoint unreachable
        vm.checkAuth()
        advanceUntilIdle()
        // Spec: cannot reach server → fall back to Dashboard to avoid blocking the user
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun login_success_checksOnboardingStatus() = runTest(testDispatcher) {
        fakeApi.nextLoginResult = LoginResult.Success
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = false)
        // Transitional flag gate (no route in the state response).
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.login("admin", "changeme")
        advanceUntilIdle()
        assertTrue(vm.isAuthenticated)
        assertEquals("admin", vm.username)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
    }

    @Test
    fun login_blankCredentials_showsErrorWithoutApiCall() = runTest(testDispatcher) {
        vm.login("", "")
        advanceUntilIdle()
        assertFalse(vm.isAuthenticated)
        assertNotNull(vm.loginError)
        assertNull(fakeApi.loginCalls) // no API call made
    }

    @Test
    fun login_failure_showsLoginError() = runTest(testDispatcher) {
        fakeApi.nextLoginResult = LoginResult.Failure("Invalid credentials")
        vm.login("admin", "wrong")
        advanceUntilIdle()
        assertFalse(vm.isAuthenticated)
        assertEquals("Invalid credentials", vm.loginError)
        // Login failure does not navigate — currentScreen stays at the initial
        // cold-start Loading value (design D5) since no routing ran.
        assertEquals(Screen.Loading, vm.currentScreen)
    }

    @Test
    fun login_rateLimited_setsFlag() = runTest(testDispatcher) {
        fakeApi.nextLoginResult = LoginResult.RateLimited
        vm.login("admin", "changeme")
        advanceUntilIdle()
        assertTrue(vm.isRateLimited)
    }

    // ---------------------------------------------------------------
    // Busy-state regressions (change: disable-actions-in-flight)
    //
    // isLoading is the single source of truth behind LocalActionBusy; these
    // tests pin the in-flight windows of every server-action method so a
    // button can never re-enable between a response and its routing.
    // Mid-request state is observed via delay hooks on the fake + runCurrent()
    // (StandardTestDispatcher runs the coroutine up to the first suspension).
    // ---------------------------------------------------------------

    @Test
    fun login_holdsIsLoadingThroughRouting_untilDestinationIsSet() = runTest(testDispatcher) {
        // Regression: login() used to clear isLoading right after the login
        // response, re-enabling the Login button while checkOnboardingStatus()
        // was still routing (visible as a disabled → enabled → redirect flash).
        fakeApi.nextLoginResult = LoginResult.Success
        fakeApi.nextOnboardingStatus =
            OnboardingStatus(enableBankingConfigured = false)
        // Transitional flag gate (no route in the state response) — the
        // status delay hook suspends routing inside getOnboardingStatus,
        // which runs after the state call on the route==null path.
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        fakeApi.onboardingStatusCallDelayMs = 1_000L

        vm.login("admin", "changeme")
        runCurrent() // login response arrived; routing suspended inside getOnboardingStatus

        // Still busy while routing is in flight — the button must stay disabled.
        assertTrue(vm.isLoading)
        // Authenticated, but routing hasn't completed: still on the transient
        // loading screen, not yet on the destination.
        assertTrue(vm.isAuthenticated)
        assertEquals(Screen.Loading, vm.currentScreen)

        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertTrue(vm.isAuthenticated)
        assertEquals(Screen.Onboarding, vm.currentScreen)
    }

    @Test
    fun login_failure_clearsIsLoadingImmediately() = runTest(testDispatcher) {
        fakeApi.nextLoginResult = LoginResult.Failure("Invalid credentials")
        vm.login("admin", "wrong")
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertNotNull(vm.loginError)
    }

    @Test
    fun startOnboarding_setsIsLoadingDuringRequest() = runTest(testDispatcher) {
        // Regression: "Send login email" never raised the busy flag, so the
        // button stayed clickable while the start request was in flight.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete) // poll terminates
        fakeApi.startCallDelayMs = 1_000L

        vm.startOnboarding("admin@example.com")
        runCurrent() // suspended inside the start request

        assertTrue(vm.isLoading)
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
    }

    @Test
    fun startOnboarding_error_clearsIsLoading() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Error("Server returned 500")
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertNotNull(vm.onboardingError)
    }

    @Test
    fun loadAspsps_setsIsLoadingDuringRequest() = runTest(testDispatcher) {
        // Regression: the ASPSP catalog fetch (incl. the Retry path) never
        // raised the busy flag, leaving every other action button enabled.
        fakeApi.nextAspspsResult = AspspsResult.Ok(emptyList())
        fakeApi.aspspsCallDelayMs = 1_000L

        vm.loadAspsps()
        runCurrent() // suspended inside the fetch

        assertTrue(vm.isLoading)
        assertTrue(vm.aspspsState is AspspsState.Loading)
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertTrue(vm.aspspsState is AspspsState.Loaded)
    }

    @Test
    fun submitRegistration_setsIsLoadingDuringRequest() = runTest(testDispatcher) {
        // Regression: the complete-onboarding request never raised the busy
        // flag, so sibling action buttons stayed enabled during registration.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertFalse(vm.isLoading)

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        fakeApi.completeCallDelayMs = 1_000L
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        runCurrent() // suspended inside completeOnboarding

        assertTrue(vm.isLoading)
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        // task 7.2 SPA: sandbox registration (auto-activated) continues at
        // BankSelection — the onboarding gate stays open until the first
        // session is authorized.
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun resetOnboarding_setsIsLoadingDuringRequest() = runTest(testDispatcher) {
        // Navigate-and-fire control ("Restart onboarding" / "Start over" /
        // "Back to email" → POST reset): must disable while the POST runs.
        fakeApi.resetCallDelayMs = 1_000L

        vm.resetOnboarding()
        runCurrent() // suspended inside the reset POST

        assertTrue(vm.isLoading)
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertEquals(1, fakeApi.resetCallCount)
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
    }

    @Test
    fun cancelLinking_setsIsLoadingDuringRequest() = runTest(testDispatcher) {
        // Navigate-and-fire control ("Back to bank list" on LinkingProgress →
        // POST cancel-linking): must disable while the POST runs.
        fakeApi.cancelLinkingCallDelayMs = 1_000L

        vm.cancelLinking()
        runCurrent() // suspended inside the cancel POST

        assertTrue(vm.isLoading)
        advanceUntilIdle()
        assertFalse(vm.isLoading)
        assertEquals(1, fakeApi.cancelLinkingCallCount)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun startBankSetup_persistsBankSelectionStage_viaCancelLinking() = runTest(testDispatcher) {
        // ActivationGuide → "Start Bank Setup" → BankSelection: the forward
        // transition must persist the view position (stage `bank_selection`)
        // so an F5 on the bank list restores it instead of bouncing back to
        // the ActivationGuide (resolver: inactiveNeverLinked rung). The
        // cancel-linking endpoint is the spec's "user deliberately at the bank
        // list" touchpoint — reused here fire-and-forget.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "activation_guide",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)

        vm.startBankSetup()

        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        advanceUntilIdle()
        assertEquals(1, fakeApi.cancelLinkingCallCount)
    }

    // ---------------------------------------------------------------
    // Onboarding: start → wait → complete (tasks 7.3–7.7)
    // ---------------------------------------------------------------

    @Test
    fun startOnboarding_success_staysInWaitingForAuthentication() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        // Pending forever — we just want to verify the WaitingForAuthentication state.
        fakeApi.waitStatusSequence = listOf(WaitStatus.Pending)
        fakeApi.waitStatusRepeat = true
        vm.startOnboarding("admin@example.com")
        // Bounded: let the start coroutine run + first poll iteration
        advanceTimeBy(2000L)
        runCurrent()
        assertEquals(OnboardingStep.WaitingForAuthentication, vm.onboardingStep)
        assertEquals("state-abc", vm.onboardingStateToken)
        assertEquals("https://example.com/cb", vm.onboardingDerivedRedirectUrl)
        assertEquals("admin@example.com", vm.onboardingEmail)
        assertNull(vm.onboardingError)
        assertEquals(1, fakeApi.startCalls.size)
        assertEquals("admin@example.com", fakeApi.startCalls.last())
        // CRITICAL: cancel viewModelScope before runTest cleanup's advanceUntilIdle().
        // The poll loop is infinite (Pending forever); without this, the cleanup
        // would hang trying to advance past the infinite delay() rescheduling.
        vm.dispose()
    }

    @Test
    fun startOnboarding_error_setsOnErrorAndStaysOnEmailEntry() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Error("Server returned 500")
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
        assertEquals("Server returned 500", vm.onboardingError)
        assertNull(vm.onboardingStateToken)
    }

    @Test
    fun cancelOnboarding_resetsStateAndReturnsToEmailEntry() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Pending)
        fakeApi.waitStatusRepeat = true
        vm.startOnboarding("admin@example.com")
        advanceTimeBy(2000L)
        runCurrent()
        assertEquals(OnboardingStep.WaitingForAuthentication, vm.onboardingStep)

        vm.cancelOnboarding()
        advanceUntilIdle() // Safe — poll job cancelled synchronously
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
        assertNull(vm.onboardingStateToken)
        assertNull(vm.onboardingDerivedRedirectUrl)
        assertEquals("", vm.onboardingEmail)
        assertNull(vm.onboardingError)
        assertFalse(vm.onboardingIsVerifying)
        assertNull(vm.onboardingResultActive)
    }

    @Test
    fun loadDerivedRedirectUrl_storesResult() = runTest(testDispatcher) {
        fakeApi.nextRedirectUrl = "https://bankteller.example.com/enable-banking-callback"
        vm.loadDerivedRedirectUrl()
        advanceUntilIdle()
        assertEquals("https://bankteller.example.com/enable-banking-callback", vm.onboardingDerivedRedirectUrl)
    }

    @Test
    fun startWaitingPoll_advancesToRegistrationReviewOnComplete() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        // Poll observes Complete on first iteration → RegistrationReview
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
    }

    @Test
    fun startWaitingPoll_continuesPollingOnPending() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Pending, WaitStatus.Pending, WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertEquals(3, fakeApi.pollCalls.size)
        assertEquals("state-abc", fakeApi.pollCalls.last())
    }

    @Test
    fun pollAuthFailed_setsErrorAndTransitionsToEmailEntry() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.AuthFailed)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        // AuthFailed breaks the poll loop and resets to EmailEntry with an error.
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
        assertEquals("Your login link is invalid or expired. Please restart onboarding.", vm.onboardingError)
        // State token and other onboarding state are cleared by resetOnboardingState().
        assertNull(vm.onboardingStateToken)
        assertNull(vm.onboardingDerivedRedirectUrl)
        assertEquals("", vm.onboardingEmail)
    }

    @Test
    fun startOnboarding_clearsStaleAuthFailedErrorBeforeNewAttempt() = runTest(testDispatcher) {
        // First attempt: AuthFailed leaves a stale error on EmailEntry.
        fakeApi.nextStartResult = StartResult.Success(state = "state-1", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.AuthFailed)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
        assertNotNull(vm.onboardingError, "first attempt should set an error")

        // Second attempt with a working link: error must be cleared so the
        // subsequent RegistrationReview screen does not show the stale message.
        fakeApi.nextStartResult = StartResult.Success(state = "state-2", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertNull(vm.onboardingError, "stale AuthFailed error must be cleared on a new successful attempt")
    }

    @Test
    fun cancelOnboarding_cancelsActivePoll() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        // Never returns Complete — poll would run indefinitely.
        // Use a finite sequence of Pending values; after the sequence, the fake
        // returns Pending indefinitely. We only advance a bounded amount so the
        // poll loop runs a few iterations, then cancel — proving cancellation
        // stops further poll calls.
        fakeApi.waitStatusSequence = listOf(WaitStatus.Pending, WaitStatus.Pending, WaitStatus.Pending)
        fakeApi.waitStatusRepeat = true
        vm.startOnboarding("admin@example.com")
        // Bounded advancement: let the startOnboarding coroutine + a few poll
        // iterations run. advanceUntilIdle() would hang because the poll loop
        // is infinite; advanceTimeBy + runCurrent bounds execution.
        advanceTimeBy(5000L)
        runCurrent()
        assertEquals(OnboardingStep.WaitingForAuthentication, vm.onboardingStep)
        assertTrue(fakeApi.pollCalls.isNotEmpty())

        vm.cancelOnboarding()
        advanceUntilIdle() // Now safe — poll job is cancelled, no infinite loop
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
        // No further poll calls after cancel
        val pollCountAfterCancel = fakeApi.pollCalls.size
        advanceUntilIdle()
        assertEquals(pollCountAfterCancel, fakeApi.pollCalls.size)
    }

    @Test
    fun logout_cancelsActivePollAndResetsState() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Pending, WaitStatus.Pending, WaitStatus.Pending)
        fakeApi.waitStatusRepeat = true
        vm.startOnboarding("admin@example.com")
        advanceTimeBy(5000L)
        runCurrent()
        assertEquals(OnboardingStep.WaitingForAuthentication, vm.onboardingStep)

        vm.logout()
        advanceUntilIdle() // Safe — poll job cancelled synchronously by logout()
        assertEquals(Screen.Login, vm.currentScreen)
        assertFalse(vm.isAuthenticated)
        // Onboarding token/email reset by resetOnboardingState() but onboardingStep
        // is NOT reset by logout() (only cancelOnboarding() resets it to EmailEntry).
        // Logout only clears: stateToken, derivedRedirectUrl, email, error, isVerifying, resultActive.
        assertNull(vm.onboardingStateToken)
        assertNull(vm.onboardingDerivedRedirectUrl)
        assertEquals("", vm.onboardingEmail)
    }

    // ---------------------------------------------------------------
    // Session-expiry watchdog + backstop (spec: session-management —
    // session-timeout feedback; client-side-session-timeout-watchdog). The
    // latch is one-shot: set by the watchdog verdict (probe/timer/focus/boot)
    // or the in-session plain-401 backstop, consumed by the login screen's
    // panel.
    // ---------------------------------------------------------------

    /** A persisted activity clock that is already past its TTL window. */
    private fun staleClock(ttlMinutes: Long): Long =
        virtualNow() - ttlMinutes * 60_000L - 1_000L

    /** Authenticates [vm] through the boot check with a payload TTL. */
    private fun authenticateWithTtl(ttlMinutes: Long) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin", ttlMinutes)
    }

    @Test
    fun sessionExpiry_checkAuthRestoresThePersistedLatch() = runTest(testDispatcher) {
        // A previous page instance latched the expiry; this boot must render it.
        localStorageSet(AppViewModel.SESSION_EXPIRED_MARKER_KEY, "20")
        fakeApi.nextAuthState = AuthState.Unauthenticated
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(20L, vm.sessionExpiredTtlMinutes, "the latch survives a reload via localStorage")
        assertEquals(Screen.Login, vm.currentScreen)
    }

    @Test
    fun sessionExpiry_backstop_inSession401LatchesKnownTtlAndRoutes() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.TTL_KEY, "15")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin") // no payload TTL
        vm.checkAuth()
        runCurrent()
        assertTrue(vm.isAuthenticated)

        vm.handleSessionExpired()

        assertEquals(15L, vm.sessionExpiredTtlMinutes)
        assertEquals(Screen.Login, vm.currentScreen)
        assertFalse(vm.isAuthenticated)
        assertEquals("15", localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
    }

    @Test
    fun sessionExpiry_backstop_anotherTabTtlRestoredFromStore() = runTest(testDispatcher) {
        // The in-memory TTL is null (the VM predates the other tab's write);
        // the latch must fall back to the persisted store.
        localStorageSet(AppViewModel.TTL_KEY, "20")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        runCurrent()
        assertNull(vm.sessionTtlMinutes, "no payload TTL was provisioned")

        vm.handleSessionExpired()

        assertEquals(20L, vm.sessionExpiredTtlMinutes)
        assertEquals("20", localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
    }

    @Test
    fun sessionExpiry_unauthorizedHookIsWiredToTheBackstop() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.TTL_KEY, "45")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        runCurrent()
        // The ApiClient's 401 interceptor invokes the view model's late-bound
        // hook; constructing the view model must install it (an unset hook
        // would leave every 401 without routing). Every 401 is plain now.
        val hook = fakeApi.onUnauthorized
        assertNotNull(hook, "AppViewModel must wire the 401 backstop onto its ApiClient")
        hook.invoke()

        assertEquals(45L, vm.sessionExpiredTtlMinutes)
        assertEquals(Screen.Login, vm.currentScreen)
    }

    @Test
    fun sessionExpiry_logoutLatchesNothingEvenAfterReload() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.TTL_KEY, "15")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        runCurrent()

        vm.logout()
        advanceUntilIdle()

        assertNull(vm.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertNull(
            localStorageGet(AppViewModel.LAST_ACTIVITY_KEY),
            "logout clears the persisted clock so a reload cannot re-latch",
        )

        // Simulated reload: no panel from the boot branch.
        val reloaded = AppViewModel(apiClient = fakeApi, now = ::virtualNow).apply { sessionLivenessEvaluationBudget = 32 }
        fakeApi.nextAuthState = AuthState.Unauthenticated
        reloaded.checkAuth()
        advanceUntilIdle()
        assertNull(reloaded.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertEquals(Screen.Login, reloaded.currentScreen)
        reloaded.dispose()
    }

    @Test
    fun sessionExpiry_reLoginConsumesTheLatch() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.TTL_KEY, "15")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        runCurrent()
        vm.handleSessionExpired()
        assertNotNull(vm.sessionExpiredTtlMinutes)

        fakeApi.nextLoginResult = LoginResult.Success
        vm.login("admin", "changeme")
        advanceUntilIdle()

        assertNull(vm.sessionExpiredTtlMinutes, "a successful re-login consumes the latch")
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
    }

    @Test
    fun sessionExpiry_dismissalSurvivesReloadViaBootBranch() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.TTL_KEY, "15")
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        runCurrent()
        vm.handleSessionExpired()
        assertNotNull(vm.sessionExpiredTtlMinutes)

        vm.dismissSessionExpiredPanel()
        assertNull(vm.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertNull(
            localStorageGet(AppViewModel.LAST_ACTIVITY_KEY),
            "dismissal clears the persisted clock so the boot branch cannot re-latch",
        )

        val reloaded = AppViewModel(apiClient = fakeApi, now = ::virtualNow).apply { sessionLivenessEvaluationBudget = 32 }
        fakeApi.nextAuthState = AuthState.Unauthenticated
        reloaded.checkAuth()
        advanceUntilIdle()
        assertNull(reloaded.sessionExpiredTtlMinutes)
        reloaded.dispose()
    }

    // ---------------------------------------------------------------
    // Watchdog evaluation path (client-side-session-timeout-watchdog 4.1)
    // ---------------------------------------------------------------

    @Test
    fun watchdog_expiredProbe401_latchesTtlAndRoutesToLogin() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Expired

        vm.checkAuth()
        advanceUntilIdle()

        assertEquals(1, fakeApi.probeCalls)
        assertEquals(15L, vm.sessionExpiredTtlMinutes)
        assertEquals(Screen.Login, vm.currentScreen)
        assertFalse(vm.isAuthenticated)
        assertEquals("15", localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
    }

    @Test
    fun watchdog_expiredProbe200_refreshesClockWithoutRouting() = runTest(testDispatcher) {
        val stale = staleClock(15)
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, stale.toString())
        authenticateWithTtl(15L)

        // A SEQUENCE: the first probe answers Alive (clock-skew self-heal);
        // the retry-cycle budget bounds the then-healthy chain.
        fakeApi.nextProbeResult = SessionProbeResult.Alive(15L)

        vm.checkAuth()
        // Precision (review finding 5.2): runCurrent processes exactly the
        // boot's checkAuth + first evaluation; a full advanceUntilIdle would
        // drain the (correctly) still-running healthy chain and blur the
        // probe-call count.
        runCurrent()

        assertEquals(1, fakeApi.probeCalls)
        assertTrue(vm.isAuthenticated, "a 200 probe verdict keeps the user in-session")
        assertNull(vm.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertTrue(vm.currentScreen != Screen.Login)
        val refreshed = localStorageGet(AppViewModel.LAST_ACTIVITY_KEY)?.toLongOrNull()
        assertNotNull(refreshed)
        assertTrue(refreshed > stale, "the probe's 200 refreshes the activity clock")
    }

    @Test
    fun watchdog_probeUnknown_staysPutWithoutLatch() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Unknown

        vm.checkAuth()
        // Precision: exactly one evaluation so the probe count is exact; the
        // bounded retry chain (still scheduled, by design) is not drained.
        runCurrent()

        assertEquals(1, fakeApi.probeCalls)
        assertTrue(vm.isAuthenticated, "a network error is NOT an expiry verdict")
        assertNull(vm.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertTrue(vm.currentScreen != Screen.Login)
    }

    @Test
    fun watchdog_liveClockDoesNotProbe() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        authenticateWithTtl(15L)

        vm.checkAuth()
        runCurrent()

        assertEquals(0, fakeApi.probeCalls, "a live clock is never probed")
        assertTrue(vm.isAuthenticated)
        assertNull(vm.sessionExpiredTtlMinutes)
    }

    @Test
    fun watchdog_timerFiresAfterRemainingWindowAndDrivesEvaluation() = runTest(testDispatcher) {
        // The clock is 5s shy of expiry: the timer arms for ~5s.
        localeClockShortOfExpiry(15L, 5_000L)
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Expired

        vm.checkAuth()
        runCurrent()
        assertEquals(0, fakeApi.probeCalls, "the timer must not fire before the window elapses")

        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(0, fakeApi.probeCalls)

        // The window elapses; the persisted clock now reads stale at fire time.
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        advanceTimeBy(10_000L)
        runCurrent()

        assertEquals(1, fakeApi.probeCalls, "the timer trigger runs the shared evaluation path")
        assertEquals(Screen.Login, vm.currentScreen)
        assertEquals(15L, vm.sessionExpiredTtlMinutes)
    }

    private fun localeClockShortOfExpiry(ttlMinutes: Long, remainingMillis: Long) {
        localStorageSet(
            AppViewModel.LAST_ACTIVITY_KEY,
            (virtualNow() - ttlMinutes * 60_000L + remainingMillis).toString(),
        )
    }

    @Test
    fun watchdog_timerReArmsAfterNotExpiredEvaluation() = runTest(testDispatcher) {
        // Regression (manual-verification 6.3 finding, silent-disarm class):
        // an evaluation that finds the clock LIVE must RE-ARM the timer —
        // the old clock-unchanged re-arm guard killed the timer here,
        // leaving the tab silent until a manual focus. Shape: a barely-live
        // clock (minutes shy of the window), a focus evaluation → live, no
        // probe → the re-armed TIMER then fires past the window and delivers
        // the expiry. The production code's live-then-stale sequence is the
        // exact manual-observation (evaluate "not expired" at the boundary;
        // the user idles on; the timer must still be alive to catch it).
        localeClockShortOfExpiry(15L, 120_000L) // 2 min left of a 15-min window
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Expired

        vm.checkAuth()
        runCurrent() // boots authenticated; the boot arms the timer (~2 min)

        // A focus evaluation while the clock is still live: "not expired",
        // no probe — and the re-arm must have happened. Precision: assert
        // BEFORE draining any scheduled timer work.
        vm.onWindowFocusTrigger()
        runCurrent()
        assertEquals(0, fakeApi.probeCalls, "a live clock is never probed (focus)")

        // The idle window truly elapses (virtual time): the re-armed timer
        // fires, finds the clock stale, probes, and routes. If the focus
        // evaluation had disarmed the timer (the regression), this never
        // happens and the assertions below fail.
        advanceTimeBy(3_000_000L) // 50 min — far past the window
        runCurrent()

        assertEquals(1, fakeApi.probeCalls, "the re-armed timer must deliver the expiry")
        assertEquals(Screen.Login, vm.currentScreen)
        assertEquals(15L, vm.sessionExpiredTtlMinutes)
    }

    @Test
    fun watchdog_unknownProbeRetriesAfterBoundedDelay() = runTest(testDispatcher) {
        // Regression (silent-disarm class): an inconclusive probe verdict
        // (network error/timeout) stays put, but the fired timer's job is
        // gone — without a scheduled retry a visible tab would never evaluate
        // again (no focus event, no API activity refreshing the clock).
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Unknown

        vm.checkAuth()
        // First evaluation only (precision): the retry chain stays scheduled.
        runCurrent()
        assertEquals(1, fakeApi.probeCalls, "the stale clock is probed once")
        assertTrue(vm.isAuthenticated, "an inconclusive verdict is NOT an expiry — stay put")
        assertNull(vm.sessionExpiredTtlMinutes, "no latch on a network failure")

        // The bounded retry delay elapses → evaluation again (still Unknown
        // → still stays put, but the chain continues instead of dying).
        advanceTimeBy(AppViewModel.SESSION_LIVENESS_RETRY_DELAY_MS + 1_000L)
        runCurrent()
        assertEquals(2, fakeApi.probeCalls, "the retry delay drives a fresh evaluation")
        assertTrue(vm.isAuthenticated)

        // And the verdict CAN still conclude later: flip to Expired and let
        // the next retry fire.
        fakeApi.nextProbeResult = SessionProbeResult.Expired
        advanceTimeBy(AppViewModel.SESSION_LIVENESS_RETRY_DELAY_MS + 1_000L)
        runCurrent()
        assertEquals(3, fakeApi.probeCalls)
        assertEquals(Screen.Login, vm.currentScreen)
        assertEquals(15L, vm.sessionExpiredTtlMinutes)
    }

    @Test
    fun watchdog_focusTriggerRunsTheSharedEvaluationPath() = runTest(testDispatcher) {
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        authenticateWithTtl(15L)
        fakeApi.nextProbeResult = SessionProbeResult.Expired

        vm.checkAuth()
        runCurrent()
        assertEquals(0, fakeApi.probeCalls)

        // The user returns after idling past the window.
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        vm.onWindowFocusTrigger()
        runCurrent()

        assertEquals(1, fakeApi.probeCalls)
        assertEquals(Screen.Login, vm.currentScreen)
        assertEquals(15L, vm.sessionExpiredTtlMinutes)
    }

    // ---------------------------------------------------------------
    // Boot branch (client-side-session-timeout-watchdog 4.2 trigger #3)
    // ---------------------------------------------------------------

    @Test
    fun boot_staleClockLatchesThePanel() = runTest(testDispatcher) {
        // 6.6(b) amendment (manual verification: server verdict wins over the
        // client's own clock reading): the boot branch is PRESENCE-based —
        // any persisted activity clock (written only by authenticated
        // responses, cleared on logout/dismissal) turns the boot's 401 into
        // the timeout verdict, regardless of how fresh the client clock
        // looks (time sync to the past, TTL shortened server-side).
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, staleClock(15).toString())
        localStorageSet(AppViewModel.TTL_KEY, "15")
        fakeApi.nextAuthState = AuthState.Unauthenticated

        vm.checkAuth()
        advanceUntilIdle()

        assertEquals(15L, vm.sessionExpiredTtlMinutes)
        assertEquals(Screen.Login, vm.currentScreen)
        assertEquals("15", localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertEquals(0, fakeApi.probeCalls, "the boot check's 401 IS the verdict — no probe")
    }

    @Test
    fun boot_liveClockLatchesThePanel() = runTest(testDispatcher) {
        // Regression for the manual-verification 6.6(b) finding: a session
        // deleted/expired SERVER-side with the client clock still inside its
        // window (session pruned seconds after login; TTL shortened
        // server-side mid-session; client clock skewed to the past) must
        // STILL latch — the server's 401 is authoritative, the clock is
        // evidence of a non-deliberate end, not a staleness measurement.
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        localStorageSet(AppViewModel.TTL_KEY, "15")
        fakeApi.nextAuthState = AuthState.Unauthenticated

        vm.checkAuth()
        advanceUntilIdle()

        assertEquals(Screen.Login, vm.currentScreen)
        assertNotNull(vm.sessionExpiredTtlMinutes, "a live-looking clock must not mask the server's 401 verdict")
        assertEquals("15", localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
    }

    @Test
    fun boot_liveClockWithoutKnownTtlLatchesUntimedCopy() = runTest(testDispatcher) {
        // The TTL store may be empty (pre-change server, cleared storage):
        // the PRESENCE verdict still latches, with the untimed panel copy.
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, virtualNow().toString())
        localStorageRemove(AppViewModel.TTL_KEY)
        fakeApi.nextAuthState = AuthState.Unauthenticated

        vm.checkAuth()
        advanceUntilIdle()

        assertEquals(
            AppViewModel.UNTIMED_SESSION_EXPIRY_TTL_MINUTES,
            vm.sessionExpiredTtlMinutes,
            "unknown TTL latches the untimed copy, never a fabricated window",
        )
        assertEquals(Screen.Login, vm.currentScreen)
    }

    @Test
    fun boot_absentClockDoesNotLatch() = runTest(testDispatcher) {
        // Fresh visit: no activity clock, never a panel.
        localStorageSet(AppViewModel.TTL_KEY, "15")
        fakeApi.nextAuthState = AuthState.Unauthenticated

        vm.checkAuth()
        advanceUntilIdle()

        assertNull(vm.sessionExpiredTtlMinutes)
        assertNull(localStorageGet(AppViewModel.SESSION_EXPIRED_MARKER_KEY))
        assertEquals(Screen.Login, vm.currentScreen)
    }

    // ---------------------------------------------------------------
    // Activity clock + TTL provisioning (tasks 3.1 / 3.2)
    // ---------------------------------------------------------------

    @Test
    fun activityClock_successfulAuthenticatedResponseUpdatesTheClock() {
        localStorageRemove(AppViewModel.LAST_ACTIVITY_KEY)
        val before = getCurrentEpochMillis()

        fakeApi.handleResponseForActivityClock("/api/accounts", 200)

        val stored = localStorageGet(AppViewModel.LAST_ACTIVITY_KEY)?.toLongOrNull()
        assertNotNull(stored, "a 2xx on an authenticated endpoint writes the clock")
        assertTrue(stored >= before)
    }

    @Test
    fun activityClock_loginLogoutAndErrorResponsesDoNotUpdateTheClock() {
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, "12345")

        fakeApi.handleResponseForActivityClock("/api/login", 200)
        assertEquals("12345", localStorageGet(AppViewModel.LAST_ACTIVITY_KEY), "login resets the clock itself, not via the pipeline")

        fakeApi.handleResponseForActivityClock("/api/logout", 200)
        assertEquals("12345", localStorageGet(AppViewModel.LAST_ACTIVITY_KEY), "logout must not look like activity")

        fakeApi.handleResponseForActivityClock("/api/accounts", 500)
        assertEquals("12345", localStorageGet(AppViewModel.LAST_ACTIVITY_KEY), "a non-2xx is not activity")

        fakeApi.handleResponseForActivityClock("/api/accounts", 401)
        assertEquals("12345", localStorageGet(AppViewModel.LAST_ACTIVITY_KEY))
    }

    @Test
    fun ttl_successfulLoginProvisionsTtlAndResetsTheClock() = runTest(testDispatcher) {
        // A stale clock from the prior session must not survive the login.
        localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, "1000")
        fakeApi.nextLoginResult = LoginResult.Success
        fakeApi.nextLoginTtlMinutes = 15L

        val before = virtualNow()
        vm.login("admin", "changeme")
        advanceUntilIdle()
        val after = virtualNow()

        assertEquals("15", localStorageGet(AppViewModel.TTL_KEY))
        assertEquals(15L, vm.sessionTtlMinutes)
        val stored = localStorageGet(AppViewModel.LAST_ACTIVITY_KEY)?.toLongOrNull()
        assertNotNull(stored)
        assertTrue(stored in before..after, "a successful login RESETS the activity clock to now")
    }

    @Test
    fun ttl_survivesViewModelReinitAndUpdatesOnRelogin() = runTest(testDispatcher) {
        fakeApi.nextLoginResult = LoginResult.Success
        fakeApi.nextLoginTtlMinutes = 20L
        vm.login("admin", "pw")
        advanceUntilIdle()
        assertEquals(20L, vm.sessionTtlMinutes)
        assertEquals("20", localStorageGet(AppViewModel.TTL_KEY))

        // A fresh page instance restores the provisioned TTL from storage.
        val reloaded = AppViewModel(apiClient = fakeApi, now = ::virtualNow).apply { sessionLivenessEvaluationBudget = 32 }
        assertEquals(20L, reloaded.sessionTtlMinutes)
        reloaded.dispose()

        // Re-login with a changed TTL (env restart) picks up the new value.
        fakeApi.nextLoginTtlMinutes = 35L
        vm.login("admin", "pw")
        advanceUntilIdle()
        assertEquals(35L, vm.sessionTtlMinutes)
        assertEquals("35", localStorageGet(AppViewModel.TTL_KEY))
    }

    // ---------------------------------------------------------------
    // submitRegistration (tasks 7.6, 7.7, 8.5-SPA, 8.10-SPA)
    // ---------------------------------------------------------------

    @Test
    fun submitRegistration_successActive_transitionsToDashboard() = runTest(testDispatcher) {
        // Set up: start onboarding, advance to RegistrationReview
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)

        // Submit registration — active=true → Dashboard
        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertEquals(true, vm.onboardingResultActive)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals(1, fakeApi.completeCalls?.size)
    }

    @Test
    fun submitRegistration_successInactive_transitionsToActivationGuide() = runTest(testDispatcher) {
        // task 8.10-SPA state-machine: active=false → activation guide
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = false, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = ProductionFieldOverrides(
                description = "BankTeller",
                gdprEmail = "admin@example.com",
                privacyUrl = "https://example.com/privacy",
                termsUrl = "https://example.com/terms",
            ),
        )
        advanceUntilIdle()
        assertEquals(false, vm.onboardingResultActive)
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
        // Screen stays whatever it was — submitRegistration doesn't change currentScreen
        // to Login; it only navigates to Dashboard if active==true, else stays Onboarding.
        // Since isAuthenticated was never set (no checkAuth/login call), currentScreen
        // is still Loading (the initial cold-start value). In a real flow, the user
        // would have already authenticated.
        // We only assert the onboarding step here; currentScreen behavior is tested
        // implicitly via the startOnboarding → submitRegistration success+active path.
    }

    @Test
    fun submitRegistration_successActiveAbsent_treatsAsInactive() = runTest(testDispatcher) {
        // active=null → spec: treat as unknown/false → activation guide
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = null, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertNull(vm.onboardingResultActive)
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
    }

    @Test
    fun submitRegistration_failure_nonRetryable_staysOnVerifying() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(
            success = false, active = null,
            error = "Your login session has expired. Please restart the onboarding flow.",
            retryable = false,
        )
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        // Non-retryable: stay on Verifying so the error + "Restart onboarding" is shown.
        assertEquals(OnboardingStep.Verifying, vm.onboardingStep)
        assertEquals("Your login session has expired. Please restart the onboarding flow.", vm.onboardingError)
        assertFalse(vm.onboardingIsVerifying)
    }

    @Test
    fun submitRegistration_failure_retryable_transitionsToRegistrationReview() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(
            success = false, active = null,
            error = "Enable Banking rejected the registration: bad url",
            retryable = true,
        )
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        // Retryable: go back to RegistrationReview so the user can fix and resubmit.
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertEquals("Enable Banking rejected the registration: bad url", vm.onboardingError)
        assertFalse(vm.onboardingIsVerifying)
    }

    @Test
    fun submitRegistration_failureWithNullError_usesDefaultMessage() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = false, active = null, error = null)
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertEquals("Registration failed", vm.onboardingError)
    }

    @Test
    fun submitRegistration_withoutStateToken_shortCircuits() = runTest(testDispatcher) {
        // No onboardingStateToken set → submitRegistration returns early
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        // No API call made
        assertEquals(0, fakeApi.completeCalls?.size)
        // No state change — currentScreen stays at the initial cold-start
        // Loading value (design D5) since no routing ran.
        assertEquals(Screen.Loading, vm.currentScreen)
    }

    @Test
    fun submitRegistration_passesAllParametersToApi() = runTest(testDispatcher) {
        fakeApi.nextStartResult = StartResult.Success(state = "state-xyz", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        val overrides = ProductionFieldOverrides(
            description = "BankTeller",
            gdprEmail = "admin@example.com",
            privacyUrl = "https://example.com/privacy",
            termsUrl = "https://example.com/terms",
        )
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://derived.example.com/cb",
            productionOverrides = overrides,
        )
        advanceUntilIdle()
        val call = fakeApi.completeCalls?.last()
        assertNotNull(call)
        assertEquals("state-xyz", call.state)
        assertEquals("PRODUCTION", call.environment)
        assertEquals("https://derived.example.com/cb", call.redirectUrl)
        assertEquals(overrides, call.overrides)
    }

    @Test
    fun submitRegistration_setsIsVerifyingFlagDuringCall_thenClearsOnCompletion() = runTest(testDispatcher) {
        // Verifies that onboardingIsVerifying is set to true before the API call
        // and cleared after it returns (error path included).
        // NOTE: We verify the cleared state on the error path; the "true during" state
        // is structurally guaranteed by the order of operations in submitRegistration:
        //   onboardingIsVerifying = true; viewModelScope.launch { ...; onboardingIsVerifying = false }
        // The async gap between setting and clearing is what we observe here.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = false, active = null, error = "fail")
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        // Synchronously after launching: should be in verifying state.
        assertTrue(vm.onboardingIsVerifying)
        advanceUntilIdle()
        // After completion: flag cleared.
        assertFalse(vm.onboardingIsVerifying)
        assertEquals("fail", vm.onboardingError)
    }

    @Test
    fun submitRegistration_sandboxEnvironment_doesNotRequireOverrides() = runTest(testDispatcher) {
        // task 8.4-SPA: SANDBOX environment (user actively selects SANDBOX, overriding PRODUCTION default)
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null, // null is valid for SANDBOX
        )
        advanceUntilIdle()
        // task 7.2 SPA: a sandbox registration (auto-activated) does NOT close
        // the onboarding gate — the SPA continues at BankSelection directly
        // (the ActivationGuide's two-step linking copy is production-only).
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertEquals("SANDBOX", vm.registrationEnvironment)
        val call = fakeApi.completeCalls?.last()
        assertNotNull(call)
        assertEquals("SANDBOX", call.environment)
        assertNull(call.overrides)
    }

    // ---------------------------------------------------------------
    // Sandbox environment branch (task 7.2 SPA): BankSelection advance
    // ---------------------------------------------------------------

    @Test
    fun linkAccounts_sandboxEnvironment_skipsLinkingAdvancesToAuthProgress() = runTest(testDispatcher) {
        // Scenario: registration environment known SANDBOX (in-session from
        // registration selection) → selecting a bank advances DIRECTLY to
        // AuthProgress — no linking step, no linking API call.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        // selectAspsp triggers a catalog fetch via LaunchedEffect-free path? —
        // the ViewModel test drives loadAspsps directly; provide the catalog
        // and select the bank, then confirm the link first.
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L))
        )
        vm.loadAspsps()
        advanceUntilIdle()
        assertFalse(vm.isBankLinked(Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L)))

        // Selecting advances directly to authorization via startAuth.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://sandbox/sca")
        vm.selectAspsp(Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L))
        vm.linkAccounts()
        advanceUntilIdle()

        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://sandbox/sca", vm.authRedirectUrl)
        assertNull(vm.linkAuthorizationUrl)
        assertEquals(0, fakeApi.linkAccountsCallCount)
        assertEquals(1, fakeApi.startAuthCalls.size)
    }

    @Test
    fun linkAccounts_unknownEnvironment_keepsLinkFirstPath() = runTest(testDispatcher) {
        // Scenario: environment unknown (null) + bank not in linked_banks →
        // link-first path kept.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            environment = null, // unknown — SPA must NOT guess sandbox
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertNull(vm.registrationEnvironment)

        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("SomeBank", "DE", "BIC1", null, listOf("personal"), 86400L))
        )
        vm.loadAspsps()
        advanceUntilIdle()

        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.selectAspsp(Aspssp("SomeBank", "DE", "BIC1", null, listOf("personal"), 86400L))
        vm.linkAccounts()
        advanceUntilIdle()

        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertEquals("https://enablebanking.com/auth", vm.linkAuthorizationUrl)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun checkAuth_stateEnvironmentSandbox_knownOnColdBoot() = runTest(testDispatcher) {
        // Task 7.2 SPA: the state endpoint's `environment` re-export populates
        // the VM on cold boot, so the BankSelection branch applies even when
        // the user did not pick the environment in-session.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            environment = "SANDBOX",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertEquals("SANDBOX", vm.registrationEnvironment)
    }

    // ---------------------------------------------------------------
    // Add-mode (tasks 7.3 – 7.5): entry, exit, structural step set,
    // auth-failure notice clearing
    // ---------------------------------------------------------------

    @Test
    fun startAddBankFlow_entersWizardAtBankSelectionInAddMode() = runTest(testDispatcher) {
        vm.startAddBankFlow()
        assertTrue(vm.addModeActive)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun addModeSteps_setStructurallyExcludesOnboardingOnlySteps() = runTest(testDispatcher) {
        // Structural mode separation (task 7.4): the add-mode step set covers
        // exactly the connect steps — the onboarding-only steps (email entry,
        // waiting for authentication, registration review, verifying,
        // activation guide) are not members, so mode-aware step resolution
        // can never render them while add-mode is active.
        assertEquals(
            setOf(
                OnboardingStep.BankSelection,
                OnboardingStep.LinkingProgress,
                OnboardingStep.AuthProgress,
            ),
            AddModeSteps,
        )
        // The five onboarding-only steps are excluded.
        val onboardingOnly = OnboardingStep.entries.filter { it !in AddModeSteps }
        assertEquals(5, onboardingOnly.size)
        assertEquals(OnboardingStep.EmailEntry, onboardingOnly[0])
        assertEquals(OnboardingStep.WaitingForAuthentication, onboardingOnly[1])
        assertEquals(OnboardingStep.RegistrationReview, onboardingOnly[2])
        assertEquals(OnboardingStep.Verifying, onboardingOnly[3])
        assertEquals(OnboardingStep.ActivationGuide, onboardingOnly[4])

        // Resolution stays mode-aware: without a reachable onboarding-only
        // step in add-mode there is nothing to coerce, but the resolver never
        // fabricates one either (connect steps pass through unchanged).
        vm.startAddBankFlow()
        assertEquals(OnboardingStep.BankSelection, vm.resolvedWizardStep)
    }

    @Test
    fun exitAddMode_abandonsToDashboardAndClearsSignals() = runTest(testDispatcher) {
        // Wizard exit in add-mode abandons to the dashboard (task 7.4): the
        // cancel-linking stage write is a dead letter; stale one-shot
        // authError is cleared.
        // Seed the one-shot signals through the public gate (authCompleted +
        // authFailed routes to Dashboard with the signals set).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = true,
            authErrorKind = "technical",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals("server_error", vm.authError)
        assertTrue(vm.authFailed)
        assertEquals("technical", vm.authErrorKind)

        vm.startAddBankFlow()
        assertTrue(vm.isAddMode)
        vm.exitAddMode()
        assertFalse(vm.addModeActive)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertNull(vm.authError)
        assertFalse(vm.authFailed)
        assertNull(vm.authErrorKind)
        advanceUntilIdle()
        assertTrue(fakeApi.cancelLinkingCallCount >= 1)
    }

    @Test
    fun dismissAuthFailureNotice_clearsSignalsAndFiresCancelLinking() = runTest(testDispatcher) {
        // Task 7.5: dismissal consumes and clears the one-shot signals
        // (locally + server-side via cancel-linking) so the notice cannot
        // recur on subsequent cold boots.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = true,
            authErrorKind = "technical",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.authFailed)

        vm.dismissAuthFailureNotice()
        assertNull(vm.authError)
        assertFalse(vm.authFailed)
        assertNull(vm.authErrorKind)
        // Dismissal stays on the dashboard.
        assertEquals(Screen.Dashboard, vm.currentScreen)
        advanceUntilIdle()
        assertTrue(fakeApi.cancelLinkingCallCount >= 1)
    }

    @Test
    fun retryAddBankFlow_clearsSignalsAndFreshSelectionAtBankSelection() = runTest(testDispatcher) {
        // Task 7.5: retry re-enters the add-flow at bank selection (fresh
        // selection) — never a direct re-POST /api/auth with stale state.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = true,
            authErrorKind = "technical",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.authFailed)

        vm.retryAddBankFlow()
        assertTrue(vm.addModeActive)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertNull(vm.authError)
        assertFalse(vm.authFailed)
        assertNull(vm.authErrorKind)
        advanceUntilIdle()
        assertTrue(fakeApi.cancelLinkingCallCount >= 1)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    // ---------------------------------------------------------------
    // Re-authorization mode (tasks 9.3/9.5, 10.1/10.2)
    // ---------------------------------------------------------------

    @Test
    fun startReauthorizationFlow_entersWizardAtAuthProgressWithPreselectedBank() = runTest(testDispatcher) {
        // Task 9.3: the consent notices' action enters the wizard DIRECTLY at
        // AuthProgress with the bank pre-selected — bank selection is
        // skipped entirely, POST /api/auth fires with the session triple.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        val bank = BankData(
            bankName = "Nordea",
            bankCountry = "FI",
            logo = null,
            validUntil = null,
            syncState = "fresh",
            lastSyncAt = null,
            lastSuccessAt = null,
            accounts = listOf(
                AccountData(1L, "Checking", null, "EUR", "100.00", "EUR", null, null, null),
            ),
            consentBroken = false,
            psuType = "personal",
        )
        vm.startReauthorizationFlow(bank)
        assertTrue(vm.isReAuthMode)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("Nordea", vm.reAuthBank?.name)
        assertEquals("FI", vm.reAuthBank?.country)
        assertEquals("personal", vm.reAuthBank?.psuType)
        // Stored accounts present → the replacement explainer renders.
        assertTrue(vm.reAuthBank?.hasStoredAccounts == true)
        // Flow context (task 10.1): single-step re-auth — identity eyebrow
        // alone, indicator omitted.
        val flow = vm.wizardFlowContext()
        assertEquals(WizardFlowIdentity.RE_AUTHORIZATION, flow.identity)
        assertEquals("RE-AUTHORIZATION", flow.eyebrow)
        assertFalse(flow.showProgress)
        advanceUntilIdle()
        assertEquals(listOf(FakeApiClient.StartAuthCall("Nordea", "FI", "personal")), fakeApi.startAuthCalls)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun startReauthorizationFlow_psuTypeFallsBackToPersonal() = runTest(testDispatcher) {
        // A server predating psu_type: the re-auth POST falls back to the
        // wizard default account type, never a guess of "business".
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Demo Bank",
                bankCountry = "DE",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = null,
            ),
        )
        assertFalse(vm.reAuthBank?.hasStoredAccounts == true)
        advanceUntilIdle()
        assertEquals(listOf(FakeApiClient.StartAuthCall("Demo Bank", "DE", "personal")), fakeApi.startAuthCalls)
    }

    @Test
    fun startReauthorizationFlow_prefetchesAspspsCatalog_soSandboxCredentialsResolve() = runTest(testDispatcher) {
        // Regression: the direct re-auth path (dashboard "Refresh
        // authorization" → AuthProgress) never fetched the ASPSP catalog —
        // aspspsState stayed in its cold-boot Loading state, reAuthBankAspsp
        // resolved null, and the sandbox credentials panel never composed
        // nor did the Continue click open the credentials popup. The flow
        // now runs the same D11 background prefetch the resume paths use.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(
                Aspssp(
                    "Nordea", "FI", "BIC1", null, listOf("personal"), 86400L,
                    sandbox = SandboxCredentials(listOf(SandboxUser("user", "pass"))),
                ),
            ),
        )
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        // The prefetch fired with the flow start — exactly once (dedup
        // through the shared fetch job; the coroutine only executes once
        // the test dispatcher runs it).
        advanceUntilIdle()
        assertEquals(1, fakeApi.aspspsCallCount)
        // The catalog landed and the re-auth bank resolves in it: the
        // AuthProgress sandbox-credentials panel and the auto-open popup
        // (authProgressSandboxBank → reAuthBankAspsp) both find the bank.
        assertTrue(vm.aspspsState is AspspsState.Loaded)
        val aspsp = vm.reAuthBankAspsp
        assertNotNull(aspsp)
        assertEquals("Nordea", aspsp.name)
        assertEquals("FI", aspsp.country)
        assertNotNull(aspsp.sandbox)
    }

    @Test
    fun authProgressSandboxGating_activeWhileCatalogInFlight() = runTest(testDispatcher) {
        // D10 race fix (task 7.2): in SANDBOX re-auth mode the forward button's
        // enablement is gated while the ASPSP catalog is still Loading and the
        // sandbox bank cannot resolve — an enabled button in that window would
        // redirect WITHOUT the credentials popup opening. Rendering is a Compose
        // concern; this pins the state-machine predicate the button consumes.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
            authFailed = false,
            route = "dashboard",
            environment = "SANDBOX",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals("SANDBOX", vm.registrationEnvironment)

        // Hold the catalog in flight while the re-auth flow starts (startAuth
        // has no delay, so only the ASPSP fetch stays suspended).
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("Nordea", "FI", "BIC1", null, listOf("personal"), 86400L)),
        )
        fakeApi.aspspsCallDelayMs = 1_000L
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        // StandardTestDispatcher trap: run the scheduled coroutines to the
        // current virtual time BEFORE asserting — startAuth completes, the
        // catalog fetch suspends inside its delay (still Loading).
        runCurrent()

        assertTrue(vm.aspspsState is AspspsState.Loading)
        assertTrue(
            authProgressSandboxGatingActive(vm),
            "catalog in flight + unresolved sandbox bank must gate the button",
        )

        // Once the catalog lands (bank resolvable) the gating releases.
        advanceUntilIdle()
        assertTrue(vm.aspspsState is AspspsState.Loaded)
        assertFalse(authProgressSandboxGatingActive(vm))
    }

    @Test
    fun authProgressSandboxGating_releasesOnCatalogError() = runTest(testDispatcher) {
        // D10: a catalog failure must NEVER dead-end the step — the failure
        // card + docs link carry the manual path and the forward button enables
        // ungated, so the gating predicate goes false on Error.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
            authFailed = false,
            route = "dashboard",
            environment = "SANDBOX",
        )
        vm.checkAuth()
        advanceUntilIdle()

        fakeApi.nextAspspsResult = AspspsResult.Error("Catalog unreachable")
        fakeApi.aspspsCallDelayMs = 0L
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        advanceUntilIdle()

        assertTrue(vm.aspspsState is AspspsState.Error)
        assertFalse(
            authProgressSandboxGatingActive(vm),
            "a catalog error releases the gating (never dead-end the step)",
        )
    }

    @Test
    fun authProgressSandboxGating_inertOutsideSandbox() = runTest(testDispatcher) {
        // D10: the catalog gating is SANDBOX-only — a PRODUCTION re-auth must
        // keep the forward button enabled regardless of catalog state.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
            authFailed = false,
            route = "dashboard",
            environment = "PRODUCTION",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals("PRODUCTION", vm.registrationEnvironment)

        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("Nordea", "FI", "BIC1", null, listOf("personal"), 86400L)),
        )
        fakeApi.aspspsCallDelayMs = 1_000L
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        runCurrent()
        assertTrue(vm.aspspsState is AspspsState.Loading)
        assertFalse(authProgressSandboxGatingActive(vm))
        advanceUntilIdle()
    }

    @Test
    fun exitReAuthMode_abandonsToDashboardAndClearsSignals() = runTest(testDispatcher) {
        // Task 10.2: "Back to dashboard" in re-auth mode mirrors the add-mode
        // exit — cancel-linking clears the server-side one-shot signals.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        assertTrue(vm.isReAuthMode)
        vm.exitReAuthMode()
        assertFalse(vm.isReAuthMode)
        assertNull(vm.reAuthBank)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        advanceUntilIdle()
        assertTrue(fakeApi.cancelLinkingCallCount >= 1)
    }

    @Test
    fun retryAuthFailureNotice_reAuthorizationFailure_reentersDirectReAuthWithStagedBank() = runTest(testDispatcher) {
        // Task 9.5 COLD BOOT: the client state is gone after the EB callback.
        // The server keeps authCompleted outranking every stored stage, so a
        // FAILED re-authorization lands on the DASHBOARD with auth_error set
        // and the staged bank still reported (stage_bank is only cleared on
        // auth SUCCESS). The staged bank matches a CONNECTED /api/accounts
        // bank → re-auth failure → retry re-enters the DIRECT re-authorization
        // path at AuthProgress with the SAME bank pre-selected (bank
        // selection would block the connected bank).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = false,
            authErrorKind = "technical",
            selectedBank = null,
            route = "dashboard",
            stageBank = SelectedBank("Nordea", "FI", "personal"),
        )
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(
                    BankData(
                        bankName = "Nordea",
                        bankCountry = "FI",
                        logo = null,
                        validUntil = null,
                        syncState = "fresh",
                        lastSyncAt = null,
                        lastSuccessAt = null,
                        accounts = listOf(
                            AccountData(1L, "Checking", null, "EUR", "100.00", "EUR", null, null, null),
                        ),
                        consentBroken = false,
                        psuType = "personal",
                    ),
                ),
                syncInProgress = false,
            ),
        )
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals("server_error", vm.authError)
        assertTrue(vm.accountsData?.banks?.any { it.bankName == "Nordea" } == true)

        vm.retryAuthFailureNotice()
        assertTrue(vm.isReAuthMode)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("Nordea", vm.reAuthBank?.name)
        assertEquals("personal", vm.reAuthBank?.psuType)
        // The one-shot failure signals are consumed by the retry.
        assertNull(vm.authError)
        advanceUntilIdle()
        assertEquals(listOf(FakeApiClient.StartAuthCall("Nordea", "FI", "personal")), fakeApi.startAuthCalls)
    }

    @Test
    fun retryAuthFailureNotice_addFlowFailure_reentersBankSelection() = runTest(testDispatcher) {
        // Task 9.5 COLD BOOT: the staged bank is NOT among the connected
        // /api/accounts banks (a failed ADD-bank authorization) → retry
        // re-enters the add-flow at bank selection, never a direct POST.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = false,
            authErrorKind = "technical",
            selectedBank = null,
            route = "dashboard",
            stageBank = SelectedBank("FreshBank", "FI", "personal"),
        )
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(
                    BankData(
                        bankName = "Nordea",
                        bankCountry = "FI",
                        logo = null,
                        validUntil = null,
                        syncState = "fresh",
                        lastSyncAt = null,
                        lastSuccessAt = null,
                        accounts = emptyList(),
                        consentBroken = false,
                        psuType = "personal",
                    ),
                ),
                syncInProgress = false,
            ),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals("server_error", vm.authError)

        vm.retryAuthFailureNotice()
        assertFalse(vm.isReAuthMode)
        assertTrue(vm.isAddMode)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertNull(vm.authError)
        advanceUntilIdle()
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun retryAuthFailureNotice_withoutStagedBank_addFlowFallback() = runTest(testDispatcher) {
        // No staged bank exposed after the failure → the safest retry is the
        // add-flow at bank selection (fresh selection, no stale POST).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = "server_error",
            authFailed = false,
            authErrorKind = "technical",
            selectedBank = null,
            route = "dashboard",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals("server_error", vm.authError)

        vm.retryAuthFailureNotice()
        assertFalse(vm.isReAuthMode)
        assertTrue(vm.isAddMode)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        advanceUntilIdle()
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun wizardFlowContext_reflectsTheActiveFlow() = runTest(testDispatcher) {
        // Task 10.1: one derivation consumed by the wizard scaffold — the
        // identity/set/eyebrow follow the active flow with precedence
        // re-authorization > add-bank > initial setup.
        // Initial setup, environment unknown → production 8-step set.
        val initial = vm.wizardFlowContext()
        assertEquals(WizardFlowIdentity.INITIAL_SETUP, initial.identity)
        assertEquals(8, initial.totalSteps)
        assertEquals("INITIAL SETUP · STEP 1 OF 8", initial.eyebrow)

        // Add-bank (production): 3-step set at bank selection.
        vm.startAddBankFlow()
        val addMode = vm.wizardFlowContext()
        assertEquals(WizardFlowIdentity.ADD_A_BANK, addMode.identity)
        assertEquals(3, addMode.totalSteps)
        assertEquals("ADD A BANK · STEP 1 OF 3", addMode.eyebrow)

        // Re-authorization outranks add-mode: single-step set, eyebrow alone.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        val reAuth = vm.wizardFlowContext()
        assertEquals(WizardFlowIdentity.RE_AUTHORIZATION, reAuth.identity)
        assertEquals(1, reAuth.totalSteps)
        assertEquals("RE-AUTHORIZATION", reAuth.eyebrow)
    }

    @Test
    fun linkAccounts_connectedBank_neverSkipsLinking() = runTest(testDispatcher) {
        // Task 9.2: the skip-linking selection routing applies ONLY to banks
        // that are linked but NOT yet connected — a CONNECTED bank keeps the
        // link-first path (the UI blocks its selection outright; the routing
        // exclusion removes the add-flow's same-bank re-authorization path).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            linkedBanks = listOf(LinkedBank("LinkedBank", "FI")),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        val bank = Aspssp("LinkedBank", "FI", "BIC1", null, listOf("personal"), 86400L, connected = true)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()
        // Link-first — NO direct jump to AuthProgress.
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun resumeMode_neverActivatesInAddMode() = runTest(testDispatcher) {
        // Task 7.4: resume-mode machinery (resume card / stage-bank
        // restoration) can never activate while add-mode is active.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        val bank = SelectedBank("TestBank", "FI", "personal")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = bank,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        // Without add-mode the resume card would be offered…
        assertTrue(vm.isResumeMode)

        // …but add-mode structurally excludes the resume machinery.
        vm.startAddBankFlow()
        assertFalse(vm.isResumeMode)
    }

    // ---------------------------------------------------------------
    // Re-register flow: gate-routed RegistrationReview with no token (task "reregister")
    // ---------------------------------------------------------------

    @Test
    fun submitRegistration_reregister_noToken_successActive_transitionsToDashboard() = runTest(testDispatcher) {
        // Gate-routed: deleted app (active=false, previouslyActive=true) → RegistrationReview with null onboardingStateToken.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        // Transitional flag gate (no route in the state response).
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertNull(vm.onboardingStateToken)

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://saved.example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()

        // Server treats "reregister" as the sentinel → re-register with stored refresh token.
        assertEquals("reregister", fakeApi.completeCalls?.last()?.state)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals(true, vm.onboardingResultActive)
    }

    @Test
    fun submitRegistration_reregister_noToken_successInactive_transitionsToActivationGuide() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        // Transitional flag gate (no route in the state response).
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertNull(vm.onboardingStateToken)

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = false, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://saved.example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()

        assertEquals("reregister", fakeApi.completeCalls?.last()?.state)
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
    }

    @Test
    fun submitRegistration_reregister_noToken_retryableError_staysOnRegistrationReview() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        // Transitional flag gate (no route in the state response).
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertNull(vm.onboardingStateToken)

        fakeApi.nextCompleteResult = CompleteResult(
            success = false, active = null,
            error = "Enable Banking rejected the registration: bad url",
            retryable = true,
        )
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://saved.example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()

        assertEquals("reregister", fakeApi.completeCalls?.last()?.state)
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertEquals("Enable Banking rejected the registration: bad url", vm.onboardingError)
        assertFalse(vm.onboardingIsVerifying)
    }

    @Test
    fun submitRegistration_atRegistrationReview_withToken_passesTokenThrough() = runTest(testDispatcher) {
        // Regression: a normal (non-gate) flow still passes the real token, not "reregister".
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertEquals("state-abc", vm.onboardingStateToken)

        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "PRODUCTION",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()

        assertEquals("state-abc", fakeApi.completeCalls?.last()?.state)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    // ---------------------------------------------------------------
    // Account linking & state endpoint tests (tasks 7.3, 8.2, 8.3, 9.2-9.5, 10.1)
    // ---------------------------------------------------------------

    @Test
    fun checkAuth_stateRequiresRelogin_routesToEmailEntry() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = true,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
    }

    @Test
    fun checkAuth_stateAuthCompleted_routesToDashboard() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", "personal")
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun checkAuth_stateActiveFalse_routesToRegistrationReview() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        // Deleted app: active=false + previouslyActive=true → RegistrationReview,
        // takes precedence over linkingCompleted → Dashboard.
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        val bank = SelectedBank("TestBank", "FI", "personal")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "Bank denied authorization",
            selectedBank = bank
        )
        vm.checkAuth()
        advanceUntilIdle()
        // App inactive → RegistrationReview (re-register with preserved credentials),
        // takes precedence over linkingCompleted → Dashboard.
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertNull(vm.selectedBankFromState)
        assertEquals("Bank denied authorization", vm.authError)
    }

    @Test
    fun checkAuth_stateActiveFalseNeverActive_routesToActivationGuide() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        // Fresh PRODUCTION registration pending activation: active=false but the app
        // was never seen active → ActivationGuide, NOT RegistrationReview.
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "inactiveNeverLinked")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
        assertNull(vm.registrationInfoEmail)
    }

    @Test
    fun checkAuth_fallbackActiveFalseNeverActive_routesToActivationGuide() = runTest(testDispatcher) {
        // state == null (unreachable server) → Dashboard per 5.2: the
        // status-only fallback branch is gone; don't block the user.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "inactiveNeverLinked")
        fakeApi.nextOnboardingState = null
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun checkAuth_inactiveGate_stateBranch_loadsRegistrationInfo() = runTest(testDispatcher) {
        // state != null, active == false + previouslyActive=true → RegistrationReview + load registration info
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null
        )
        fakeApi.nextRegistrationInfo = RegistrationInfo(
            email = "saved@example.com",
            redirectUrl = "https://saved.example.com/cb",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        assertEquals("saved@example.com", vm.registrationInfoEmail)
        assertEquals("https://saved.example.com/cb", vm.registrationInfoRedirectUrl)
    }

    @Test
    fun checkAuth_inactiveGate_fallbackBranch_loadsRegistrationInfo() = runTest(testDispatcher) {
        // state == null (unreachable server) → Dashboard per 5.2: the
        // status-only fallback branch is gone; don't block the user. The
        // status appState cannot rescue routing when the state call failed —
        // no registration info is loaded on that path.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "deleted")
        fakeApi.nextOnboardingState = null
        fakeApi.nextRegistrationInfo = RegistrationInfo(
            email = "saved@example.com",
            redirectUrl = "https://saved.example.com/cb",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertNull(vm.registrationInfoEmail)
    }

    @Test
    fun checkAuth_stateLinkingCompletedNotAuthorized_resumesAtBankListWithPreselection() = runTest(testDispatcher) {
        // Gate revision (banner item g): linked but never authorized → resume at
        // the resume card for the stored bank (NOT Dashboard) —
        // onboarding counts as complete only after the first authorization.
        // AMENDED 2.1: selected_bank.psu_type is JSON null from the server —
        // the resume card must still be constructed from name/country alone.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        val bank = SelectedBank("TestBank", "FI", null)
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = bank
        )
        // Catalog data for the enrichment (8.3): the resume card merges
        // the whitelist entry with /api/aspsps data.
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        // The gate populates selectedBankFromState (name/country only) and
        // resume mode is active — the resume card IS offered despite null psu_type.
        assertEquals(bank, vm.selectedBankFromState)
        assertEquals("TestBank", vm.selectedAspsp?.name)
        assertEquals("BIC1", vm.selectedAspsp?.bic)
        assertTrue(vm.isResumeMode)
        assertEquals("", vm.selectedPsuType)
    }

    @Test
    fun dismissResumeCard_abandonsCardAndRestoresDefaults() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        val bank = SelectedBank("TestBank", "FI", "personal")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = bank
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        assertEquals("", vm.selectedPsuType)

        // Dismissing resume card abandons resume mode permanently for the session
        vm.dismissResumeCard()
        assertFalse(vm.isResumeMode)
        assertTrue(vm.resumeCardDismissed)
        assertNull(vm.selectedAspsp)
        assertEquals("personal", vm.selectedPsuType)
        // The dismissal persists: the cancel-linking POST (stage
        // `bank_selection`) fires fire-and-forget so the card stays
        // suppressed across F5.
        advanceUntilIdle()
        assertEquals(1, fakeApi.cancelLinkingCallCount)
    }

    @Test
    fun resumeCard_psuValidationAndAuthFlow() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        val bank = SelectedBank("TestBank", "FI", "personal")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = bank
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        assertEquals("", vm.selectedPsuType)

        // Attempting to continue without psu_type triggers validation error
        vm.continueResumeWithBank()
        assertEquals("Confirm your account type to continue", vm.linkError)

        // Selecting a psu_type clears validation error
        vm.selectPsuType("business")
        assertNull(vm.linkError)
        assertEquals("business", vm.selectedPsuType)

        // Now continueResumeWithBank calls startAuth (bypassing LinkingProgress)
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.continueResumeWithBank()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertNull(vm.linkAuthorizationUrl)
    }

    @Test
    fun dismissResumeCard_selectDifferentBank_linksViaLinkingProgress() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        val bank = SelectedBank("OldBank", "FI", "personal")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = bank
        )
        val newBank = Aspssp("NewBank", "DE", "BICNEW", null, listOf("personal"), 86400L)
        fakeApi.nextAspspsResult = AspspsResult.Ok(listOf(newBank))
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)

        // User chooses a different bank
        vm.dismissResumeCard()
        assertFalse(vm.isResumeMode)

        // User selects the new bank and links accounts
        vm.selectAspsp(newBank)
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()

        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertEquals("https://enablebanking.com/auth", vm.linkAuthorizationUrl)
        assertFalse(vm.isResumeMode)
    }

    @Test
    fun checkAuth_stateLinkingCompletedNotAuthorized_noSelectedBank_routesToPlainBankSelection() = runTest(testDispatcher) {
        // Linked but never authorized, and the whitelist entry carries no usable
        // selected_bank (null) → plain BankSelection without pre-selection.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = null
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertNull(vm.selectedBankFromState)
        assertNull(vm.selectedAspsp)
    }

    @Test
    fun checkAuth_stateAuthCompletedDuringOutage_routesToDashboard() = runTest(testDispatcher) {
        // D8: auth_completed is authoritative even when the whitelist fetch
        // fails — the server derives it from the local eb_sessions table, so
        // the state response reports linking_completed=false (conservative)
        // but auth_completed=true. A previously-authorized user still lands on
        // Dashboard during an EB outage.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = true,
            authError = null,
            selectedBank = null
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun checkAuth_stateLinkingCompletedAndAuthorized_routesToDashboard() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", "personal")
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertNull(vm.selectedBankFromState)
    }

    @Test
    fun checkAuth_stateWhitelistEmptyActiveTrue_routesToBankSelection() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertNull(vm.selectedBankFromState)
    }

    @Test
    fun loadAspsps_success_updatesStateToLoaded() = runTest(testDispatcher) {
        val bankList = listOf(Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L))
        fakeApi.nextAspspsResult = AspspsResult.Ok(bankList)
        vm.loadAspsps()
        advanceUntilIdle()
        val state = vm.aspspsState
        assertTrue(state is AspspsState.Loaded)
        assertEquals(bankList, state.aspsps)
    }

    @Test
    fun linkAccounts_success_storesPsuIdHashAndAuthorizationUrl() = runTest(testDispatcher) {
        val bank = Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()
        assertEquals("hash123", vm.psuIdHash)
        assertEquals("https://enablebanking.com/auth", vm.linkAuthorizationUrl)
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        // Check consuming link auth url
        assertEquals("https://enablebanking.com/auth", vm.consumeLinkAuthorizationUrl())
        assertNull(vm.linkAuthorizationUrl)
    }

    @Test
    fun linkAccounts_error_setsLinkError() = runTest(testDispatcher) {
        val bank = Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Error("Linking failed")
        vm.linkAccounts()
        advanceUntilIdle()
        assertEquals("Linking failed", vm.linkError)
    }

    @Test
    fun relinkAccount_inSessionSelection_reopensLinkingPage() = runTest(testDispatcher) {
        // Normal wizard flow: bank selected in-session (selectedBankFromState null).
        // After the user consumes the original linking URL, "Re-open linking page"
        // must fall back to the in-session selection instead of failing.
        val bank = Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()
        vm.consumeLinkAuthorizationUrl()
        assertNull(vm.selectedBankFromState)

        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth-2", "hash456")
        vm.relinkAccount()
        advanceUntilIdle()
        assertNull(vm.linkError)
        assertEquals("https://enablebanking.com/auth-2", vm.linkAuthorizationUrl)
    }

    @Test
    fun relinkAccount_withoutAnySelection_setsLinkError() = runTest(testDispatcher) {
        vm.relinkAccount()
        advanceUntilIdle()
        assertEquals("Bank information missing.", vm.linkError)
    }

    @Test
    fun relinkAccount_withNullPsuTypeFromState_requiresAccountTypeConfirmation() = runTest(testDispatcher) {
        // AMENDED 2.1: selected_bank.psu_type is null from the server. Relinking
        // must NOT fire POST /api/link-accounts without an explicit account type.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null)
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        assertEquals("TestBank", vm.selectedAspsp?.name)
        assertEquals("", vm.selectedPsuType)

        // Re-open linking with the null-psu_type stored bank → confirmation required
        vm.relinkAccount()
        advanceUntilIdle()
        assertEquals("Confirm your account type to continue", vm.linkError)
        assertNull(vm.linkAuthorizationUrl)
    }

    @Test
    fun checkLinkStatus_linkedTrue_triggersStartAuth() = runTest(testDispatcher) {
        val bank = Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        fakeApi.nextLinkStatus = true
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.checkLinkStatus()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun checkLinkStatus_linkedFalse_setsLinkError() = runTest(testDispatcher) {
        fakeApi.nextLinkStatus = false
        vm.checkLinkStatus()
        advanceUntilIdle()
        assertNotNull(vm.linkError)
        assertTrue(vm.linkError!!.contains("not been completed"))
    }

    @Test
    fun checkLinkStatus_passesBankNameAndCountryWhenKnown() = runTest(testDispatcher) {
        val bank = Aspssp("BankA", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        fakeApi.nextLinkStatus = true
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.checkLinkStatus()
        advanceUntilIdle()
        // The link-status call must carry the current bank identity as query params.
        assertEquals(1, fakeApi.linkStatusCalls.size)
        assertEquals("BankA" to "FI", fakeApi.linkStatusCalls.last())
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
    }

    @Test
    fun checkLinkStatus_passesSelectedBankFromStateWhenNoAspspSelected() = runTest(testDispatcher) {
        // Mid-wizard resume scenario (8.2/8.3): the login gate populates
        // selectedBankFromState only in the linked-but-never-authorized case;
        // for this test we simulate the post-enrichment state directly by
        // selecting the bank via the public API (as the BankSelection screen
        // would after enrichResumeSelection).
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)

        fakeApi.nextLinkStatus = true
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.checkLinkStatus()
        advanceUntilIdle()
        // selectedAspsp provides the bank identity for the link-status call.
        assertEquals(1, fakeApi.linkStatusCalls.size)
        assertEquals("TestBank" to "FI", fakeApi.linkStatusCalls.last())
    }

    // ---------------------------------------------------------------
    // Linking-session poll (linking-state-automation 4.2–4.7)
    // ---------------------------------------------------------------

    @Test
    fun linkingSessionPoll_terminalStateStopsTheLoop() = runTest(testDispatcher) {
        // Cancelled is terminal: the loop stops and the state is exposed for
        // the failure panel (4.4).
        fakeApi.linkingSessionStatusSequence = listOf(
            LinkingSessionPollState.Waiting,
            LinkingSessionPollState.Waiting,
            LinkingSessionPollState.Cancelled,
        )
        vm.startLinkingSessionPoll()
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Cancelled, vm.linkingPollState)
        // No further polls after the terminal state.
        val callsAtTerminal = fakeApi.linkingSessionStatusCalls
        advanceTimeBy(30_000L)
        runCurrent()
        assertEquals(callsAtTerminal, fakeApi.linkingSessionStatusCalls)
    }

    @Test
    fun linkingSessionPoll_transientFailureKeepsTheLoopRunning() = runTest(testDispatcher) {
        // null = transient poll-request failure (network blip / non-200) —
        // must NOT stop the loop (4.2); the next tick polls again and a
        // received terminal state ends it.
        fakeApi.linkingSessionStatusSequence = listOf(
            null,
            null,
            LinkingSessionPollState.Waiting,
            LinkingSessionPollState.Failed,
        )
        vm.startLinkingSessionPoll()
        advanceTimeBy(20_000L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Failed, vm.linkingPollState)
        assertTrue(fakeApi.linkingSessionStatusCalls >= 4)
    }

    @Test
    fun linkingSessionPoll_doneAutoAdvancesLikeCheckLinkStatusSuccess() = runTest(testDispatcher) {
        // 4.3: done → startAuth with the bank triple, transitioning to
        // AuthProgress with no user action — exactly the checkLinkStatus()
        // success path.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Done)
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        runCurrent()
        advanceUntilIdle()

        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertEquals(1, fakeApi.startAuthCalls.size)
        assertEquals("TestBank", fakeApi.startAuthCalls.last().aspspName)
        assertEquals("FI", fakeApi.startAuthCalls.last().aspspCountry)
        assertEquals("personal", fakeApi.startAuthCalls.last().psuType)
        // The poll state is cleared on auto-advance (left the step).
        assertNull(vm.linkingPollState)
    }

    @Test
    fun linkingSessionPoll_unconfirmedStopsPollAndExposesState() = runTest(testDispatcher) {
        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Unconfirmed)
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Unconfirmed, vm.linkingPollState)
        val callsAtTerminal = fakeApi.linkingSessionStatusCalls
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(callsAtTerminal, fakeApi.linkingSessionStatusCalls)
    }

    @Test
    fun linkingSessionPoll_confirmingDoesNotStopTheLoop() = runTest(testDispatcher) {
        // 4.7: the `confirming` state is NOT terminal — the loop continues at
        // the normal cadence (the server owns the confirmation retry
        // schedule); a subsequent terminal state ends it.
        fakeApi.linkingSessionStatusSequence = listOf(
            LinkingSessionPollState.Confirming,
            LinkingSessionPollState.Confirming,
            LinkingSessionPollState.Done,
        )
        vm.startLinkingSessionPoll()
        advanceTimeBy(15_000L)
        runCurrent()
        // The loop ran through both confirming ticks (3 calls) and the done
        // tick auto-advanced — poll state cleared, step left.
        assertTrue(fakeApi.linkingSessionStatusCalls >= 3)
        assertNull(vm.linkingPollState)
    }

    @Test
    fun linkingSessionPoll_cancelLinkingStopsTheLoop() = runTest(testDispatcher) {
        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Waiting)
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Waiting, vm.linkingPollState)

        vm.cancelLinking()
        advanceUntilIdle()
        // Leaving the step stops the poll and clears the exposed state (4.2).
        assertNull(vm.linkingPollState)
        val callsAtCancel = fakeApi.linkingSessionStatusCalls
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(callsAtCancel, fakeApi.linkingSessionStatusCalls)
    }

    @Test
    fun relinkAccount_keepsPollStoppedWhilePostInFlightAndRestartsOnSuccess() = runTest(testDispatcher) {
        // 4.4 (D8 window (a)): the poll stays stopped while the re-link POST
        // is in flight — a stale terminal reading of the old sessionid cannot
        // re-show the failure panel mid-retry — and restarts on success.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        // First poll run ends in the failure state that offers the retry.
        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Failed)
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Failed, vm.linkingPollState)

        // Re-link POST in flight: the call suspends, so the poll must be
        // stopped (no further status calls) while it runs.
        fakeApi.linkAccountsCallDelayMs = 300L
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://eb.example/auth?sessionid=sess-2", "hash-2")
        vm.relinkAccount()
        // Mid-POST (100ms < 300ms delay): no poll activity, poll state
        // cleared synchronously by stopLinkingSessionPoll() (waiting reset
        // only on success).
        advanceTimeBy(100L)
        runCurrent()
        assertNull(vm.linkingPollState)
        assertEquals(1, fakeApi.linkingSessionStatusCalls)

        // POST completes → the step is armed in the waiting state, but the
        // poll does NOT run yet: the user has not opened the fresh linking
        // tab, so the status cannot realistically change (poll starts on the
        // tab-open gesture, mirroring the fresh-link entry).
        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Waiting)
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(LinkingSessionPollState.Waiting, vm.linkingPollState)
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(1, fakeApi.linkingSessionStatusCalls)

        // Tab-open gesture (LaunchedEffect auto-open / button click calls
        // startLinkingSessionPoll): the poll restarts against the fresh
        // sessionid.
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        runCurrent()
        assertEquals(2, fakeApi.linkingSessionStatusCalls)
        // The restarted loop is alive (waiting is non-terminal) — stop it
        // explicitly; dispose() in tearDown would also cancel it.
        vm.cancelLinking()
        advanceUntilIdle()
    }

    @Test
    fun linkingSessionPoll_done_navigatesFirstToAuthProgressWhileAuthRequestSuspended() = runTest(testDispatcher) {
        // unify-auth-flow 3.1: on poll `done` the loop stops and clears
        // polling BEFORE the navigate-first authorization — while the auth
        // request is suspended, AuthProgress is already the visible step
        // (not LinkingProgress), with the known auth target, busy raised,
        // and no redirect URL; after success the same step holds the armed
        // URL.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        fakeApi.linkingSessionStatusSequence = listOf(LinkingSessionPollState.Done)
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.startLinkingSessionPoll()
        advanceTimeBy(5_000L)
        // The done tick fired and startAuth launched; the request is now
        // suspended in its delay — polling has stopped and the step has
        // already moved.
        runCurrent()
        assertNull(vm.linkingPollState, "polling must stop and clear before the authorization")
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("TestBank", "FI", "personal"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        // The request coroutine is suspended in its delay — the call lands
        // on completion below.
        assertTrue(fakeApi.startAuthCalls.isEmpty())
        // No further poll activity after the handoff.
        val callsAtHandoff = fakeApi.linkingSessionStatusCalls
        advanceTimeBy(15_000L)
        runCurrent()
        assertEquals(callsAtHandoff, fakeApi.linkingSessionStatusCalls)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun checkLinkStatus_success_navigatesFirstToAuthProgressWhileAuthRequestSuspended() = runTest(testDispatcher) {
        // unify-auth-flow 3.1: a successful manual link-status check shows
        // the same AuthProgress wait rather than holding LinkingProgress —
        // while the auth request is suspended, the step is already
        // AuthProgress with the known target, busy, and no URL; success arms
        // the URL on the same step.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")
        // Realistic entry: the production link-first path lands the wizard
        // on LinkingProgress (poll not started — the tab was never opened).
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://eb.example/auth?sessionid=sess-1", "hash-1")
        vm.linkAccounts()
        advanceUntilIdle()
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)

        fakeApi.nextLinkStatus = true
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.checkLinkStatus()
        runCurrent()
        // While the auth request is suspended: AuthProgress (not held
        // LinkingProgress), known target, busy, no URL.
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("TestBank", "FI", "personal"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        assertFalse(vm.linkStatusChecking)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertEquals(1, fakeApi.startAuthCalls.size)
    }

    // ---------------------------------------------------------------
    // Authorization failure (handle-authorization-failure: 4.2, 4.3, 5.5)
    // ---------------------------------------------------------------

    @Test
    fun checkAuth_stateAuthFailed_routesToAuthProgressWithFailureContext() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        // AMENDED 2.1: server reports psu_type null — bank enrichment must
        // still reach the AuthProgress failure panel.
        val bank = SelectedBank("TestBank", "FI", null)
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "server_error",
            selectedBank = bank,
            authFailed = true,
            authErrorKind = "technical",
            authorizationId = "auth-123",
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        // auth_failed routes to AuthProgress (NOT the BankSelection resume card)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        // Failure context carried into viewmodel state for display
        assertTrue(vm.authFailed)
        assertEquals("technical", vm.authErrorKind)
        assertEquals("auth-123", vm.authorizationId)
        assertEquals(bank, vm.selectedBankFromState)
        // AMENDED 4.2: cold entry must NOT adopt the (soon-null) psu_type from
        // state — the attempted account type stays unknown/empty. The retry
        // button is not offered; the user re-confirms the type at the bank list.
        assertEquals("", vm.selectedPsuType)
        // Enrichment populates the selected ASPSP (status data for the failure panel)
        assertEquals("TestBank", vm.selectedAspsp?.name)
    }

    @Test
    fun checkAuth_stateAuthFailed_doesNotAutoStartAuth() = runTest(testDispatcher) {
        // 4.3: cold entry displays the failure WITHOUT auto-running POST /api/auth
        // (display-before-clear ordering — the retry is user-initiated).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "access_denied",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
            authFailed = true,
            authErrorKind = "cancelled",
            authorizationId = "auth-456",
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        // No POST /api/auth fired on cold entry
        assertTrue(fakeApi.startAuthCalls.isEmpty())
        // No redirect URL prepared either
        assertNull(vm.authRedirectUrl)
    }

    @Test
    fun checkAuth_stateAuthFailedNullKind_routesToAuthProgress() = runTest(testDispatcher) {
        // Pre-deployment cookie: auth_error non-null but auth_error_kind null →
        // still routes to AuthProgress; the SPA renders the unexpected variant.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "some_old_error",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
            authFailed = true,
            authErrorKind = null,
            authorizationId = null,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.authFailed)
        assertNull(vm.authErrorKind)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun failureState_noStageBank_noRetryOffered() = runTest(testDispatcher) {
        // 6.5 (updated HAF transitional semantics): without a stored stage
        // bank (pre-change cookie) the direct retry is NOT offered — the
        // path forward is "Choose a different bank" → cancelLinking → bank
        // list (resume card re-confirms the account type). With a stage bank
        // the retry IS offered (see failureState_withStageBank_offersRetry
        // below).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "server_error",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
            authFailed = true,
            authErrorKind = "technical",
            authorizationId = "auth-789",
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.authFailed)
        // No stage bank stored → the retry is not offered: calling retryAuth()
        // would bail with a confirmation error, not fire POST /api/auth.
        vm.retryAuth()
        advanceUntilIdle()
        assertTrue(fakeApi.startAuthCalls.isEmpty())
        assertEquals("Confirm your account type to continue", vm.linkError)

        // The failure state's ONLY action is "Choose a different bank" →
        // cancelLinking: aborts the dead auth context and returns to BankSelection.
        vm.cancelLinking()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        assertFalse(vm.authFailed)
        assertNull(vm.authErrorKind)
        assertNull(vm.authError)
        assertNull(vm.authorizationId)
        // cancelLinking must not fire POST /api/auth either
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun cancelLinking_fromFailureState_resetsResumeSelection() = runTest(testDispatcher) {
        // 5.4: the resume/bank-list path after a failure starts with a clean
        // slate (no stale bank selection, no adopted psu_type from state).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "server_error",
            selectedBank = SelectedBank("TestBank", "FI", "personal"),
            authFailed = true,
            authErrorKind = "technical",
            authorizationId = "auth-789",
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("", vm.selectedPsuType)

        vm.cancelLinking()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        // Failure + resume context cleared; psu_type back to default (empty selection
        // for the bank list; the default value remains the "personal" prefill used by
        // selectAspsp when the user actively picks a bank in-session).
        assertNull(vm.selectedBankFromState)
        assertNull(vm.selectedAspsp)
        assertFalse(vm.isResumeMode)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    // ---------------------------------------------------------------
    // Dumb-switch route consumption (persist-onboarding-view-position 6.1)
    // ---------------------------------------------------------------

    @Test
    fun routeSwitch_emailEntry_routesToEmailEntry() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = true,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "email_entry",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.EmailEntry, vm.onboardingStep)
    }

    @Test
    fun routeSwitch_registrationReview_routesToRegistrationReviewAndLoadsInfo() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
            route = "registration_review",
        )
        fakeApi.nextRegistrationInfo = RegistrationInfo(
            email = "saved@example.com",
            redirectUrl = "https://saved.example.com/cb",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.RegistrationReview, vm.onboardingStep)
        // Pre-population via the existing registration-info call.
        assertEquals("saved@example.com", vm.registrationInfoEmail)
        assertEquals("https://saved.example.com/cb", vm.registrationInfoRedirectUrl)
    }

    @Test
    fun routeSwitch_activationGuide_routesToActivationGuide() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "activation_guide",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
    }

    @Test
    fun routeSwitch_dashboard_routesToDashboard() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            route = "dashboard",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun routeSwitch_bankSelection_routesToBankSelection() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun routeSwitch_noRoute_transitionalFallbackUsesFlagGate() = runTest(testDispatcher) {
        // 6.1: a response without `route` (server predating this change) keeps
        // the existing flag-based gate behavior — including its separate
        // GET /api/onboarding/status call.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = true,
            authError = null,
            selectedBank = null,
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun routeSwitch_stateCallFails_fallsBackToDashboard() = runTest(testDispatcher) {
        // Unreachable server (state call fails) → Dashboard, don't block the user.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = null
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun routeSwitch_registrationProgress_restoresVerifyingStep_noRegistrationForm() = runTest(testDispatcher) {
        // 9.7: route `registration_progress` (the registration task is
        // running server-side) → the verifying UI is restored with its
        // polling, NOT the registration form — a refresh cannot re-submit
        // and create a duplicate application. No registration form is
        // offered: the step is Verifying, no registration info is loaded.
        // When the task terminates the marker clears server-side; the next
        // poll observes a different route and re-routes per the remaining
        // rungs (D10: "the verifying screen re-routes itself" — no second
        // refresh). The initial gate call consumes sequence[0]; the two
        // in-flight responses keep the poll running, then the sequence is
        // exhausted and the fake falls back to the post-termination
        // activation_guide state (also served to the re-route's own gate
        // call inside checkOnboardingStatus).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        // Would-be registration-info pre-population must NOT run on this route.
        fakeApi.nextRegistrationInfo = RegistrationInfo(
            email = "saved@example.com",
            redirectUrl = "https://saved.example.com/cb",
        )
        val inFlight = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "registration_progress",
        )
        fakeApi.onboardingStateSequence = listOf(inFlight, inFlight)
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "activation_guide",
        )
        vm.checkAuth()
        // runCurrent only — the re-route poll delays 1.5 s, so it stays
        // pending (an advanceUntilIdle here would poll forever).
        runCurrent()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.Verifying, vm.onboardingStep)
        assertTrue(vm.onboardingIsVerifying)
        // No submit form offered — the RegistrationReview pre-population
        // call does not run on this route.
        assertNull(vm.registrationInfoEmail)
        assertTrue(fakeApi.completeCalls?.isEmpty() == true)

        advanceTimeBy(1500L)
        runCurrent() // poll 1: still registration_progress → keep polling
        assertEquals(OnboardingStep.Verifying, vm.onboardingStep)
        assertTrue(vm.onboardingIsVerifying)

        advanceTimeBy(1500L)
        runCurrent() // poll 2: activation_guide → re-routed off Verifying
        assertEquals(OnboardingStep.ActivationGuide, vm.onboardingStep)
        assertFalse(vm.onboardingIsVerifying)
    }

    // ---------------------------------------------------------------
    // Restore presentation (persist-onboarding-view-position 6.2)
    // ---------------------------------------------------------------

    @Test
    fun restore_linkingProgress_routesToLinkingProgressResumeWithStageBank() = runTest(testDispatcher) {
        // Reported refresh bug: mid-linking the app is still
        // inactiveNeverLinked — the stored stage must restore LinkingProgress
        // resume mode, NOT ActivationGuide.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "linking_progress",
            appState = "inactiveNeverLinked",
            onboardingStage = "linking_progress",
            stageBank = SelectedBank("TestBank", "FI", "personal"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        // Resume mode with the stored stage bank (not ActivationGuide, not the resume card).
        assertTrue(vm.isResumeMode)
        assertEquals(SelectedBank("TestBank", "FI", "personal"), vm.selectedBankFromState)
        assertEquals("personal", vm.selectedPsuType)
        assertEquals("TestBank", vm.selectedAspsp?.name)
        // No auto-started server call on cold entry.
        assertTrue(fakeApi.startAuthCalls.isEmpty())
        assertTrue(fakeApi.linkStatusCalls.isEmpty())
    }

    @Test
    fun restore_authProgress_routesToAuthProgressWithStageBank_notResumeCard() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            // A selected_bank is present (linked) — the resume card must NOT
            // be shown; the stored auth stage wins.
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "auth_progress",
            onboardingStage = "auth_progress",
            stageBank = SelectedBank("TestBank", "FI", "personal"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        // Stage bank wired into the restore machinery.
        assertEquals(SelectedBank("TestBank", "FI", "personal"), vm.stageBankFromState)
        assertEquals("TestBank", vm.selectedAspsp?.name)
        assertEquals("personal", vm.selectedPsuType)
        // No auto-started POST /api/auth on cold entry (user-initiated only).
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun restore_bankSelection_withSelectedBank_showsResumeCard() = runTest(testDispatcher) {
        // No stored stage (null) + selected_bank present → fresh-session
        // resume aid: the card shows as today.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "bank_selection",
            onboardingStage = null,
            stageBank = null,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        // Resume card shown (display concern, not a route).
        assertTrue(vm.isResumeMode)
        assertEquals(SelectedBank("TestBank", "FI", null), vm.selectedBankFromState)
        assertEquals("TestBank", vm.selectedAspsp?.name)
    }

    @Test
    fun restore_bankSelection_withStageAndSelectedBank_showsPlainFullList() = runTest(testDispatcher) {
        // Stored `bank_selection` stage + selected_bank present: the stage is
        // written only by deliberate full-list touchpoints (cancel-linking,
        // ActivationGuide start, resume-card dismissal), so it reliably
        // suppresses the resume card on restore — plain full list.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "bank_selection",
            onboardingStage = "bank_selection",
            stageBank = null,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
        // No resume card, no stage-derived pre-selection.
        assertFalse(vm.isResumeMode)
        assertNull(vm.selectedBankFromState)
    }

    @Test
    fun restore_resumeCard_firesExactlyOneAspspsFetch_andNeverBusy() = runTest(testDispatcher) {
        // D11 regression: the resume-card path fetched the ASPSP list twice
        // concurrently (enrichResumeSelection + the step's enter effect) and
        // the second fetch raised isLoading, disabling the card's Continue
        // button via LocalActionBusy even after a psu_type chip was picked.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "bank_selection",
            onboardingStage = null,
            stageBank = null,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        // Exactly one catalog fetch on the whole restore path (prefetch only;
        // the step's enter effect is suppressed on the resume path).
        assertEquals(1, fakeApi.aspspsCallCount)
        // A background prefetch is not a user action — never busy.
        assertFalse(vm.isLoading)
    }

    @Test
    fun restore_resumeCard_continueEnablesImmediatelyOncePsuTypePicked() = runTest(testDispatcher) {
        // D11: selecting a psu_type chip satisfies the card's Continue
        // condition synchronously — no busy flag may gate the button
        // (previously the enter effect's duplicate fetch held isLoading).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "bank_selection",
            onboardingStage = null,
            stageBank = null,
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        // No validation error, no busy flag: Continue's domain condition is
        // met the moment a chip is selected.
        vm.selectPsuType("business")
        assertNull(vm.linkError)
        assertFalse(vm.isLoading)
        // And the continue path works end-to-end without any extra fetch.
        val fetchesBefore = fakeApi.aspspsCallCount
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.continueResumeWithBank()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertEquals(fetchesBefore, fakeApi.aspspsCallCount)
    }

    @Test
    fun restore_linkingProgressWithLinkingCompleted_routesToLinkingProgress_explicitNewLinkWins() = runTest(testDispatcher) {
        // The user completed an earlier link, then explicitly started a new
        // one — the stored linking_progress stage routes to LinkingProgress,
        // beating the resume card.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("OldBank", "FI", null),
            authFailed = false,
            route = "linking_progress",
            onboardingStage = "linking_progress",
            stageBank = SelectedBank("NewBank", "DE", "business"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("NewBank", "DE", "BICNEW", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertTrue(vm.isResumeMode)
        // The stage bank (the explicit new link) is restored, not the
        // whitelist-derived selected_bank.
        assertEquals(SelectedBank("NewBank", "DE", "business"), vm.selectedBankFromState)
        assertEquals("NewBank", vm.selectedAspsp?.name)
    }

    // ---------------------------------------------------------------
    // Failure retry uses the attempted psu_type (6.3) + 6.5 retry semantics
    // ---------------------------------------------------------------

    @Test
    fun failureState_withStageBank_offersRetryWithAttemptedPsuType() = runTest(testDispatcher) {
        // 6.3: route auth_progress + auth_failed=true + stage_bank.psu_type
        // "business" → failure display, retry offered, retryAuth() calls
        // POST /api/auth with psu_type="business" (resolves the HAF
        // transitional gap — the whitelist-derived selected_bank cannot know
        // the type).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "server_error",
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = true,
            authErrorKind = "technical",
            authorizationId = "auth-321",
            route = "auth_progress",
            onboardingStage = "auth_progress",
            stageBank = SelectedBank("TestBank", "FI", "business"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        // Failure display (not the resume card).
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.authFailed)
        assertEquals("technical", vm.authErrorKind)
        // Display-before-clear: no auto-started POST /api/auth on cold entry.
        assertTrue(fakeApi.startAuthCalls.isEmpty())

        // The user clicks the re-surfaced "Continue to your bank" retry —
        // a fresh POST /api/auth with the attempted psu_type.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.retryAuth()
        advanceUntilIdle()
        assertEquals(1, fakeApi.startAuthCalls.size)
        val call = fakeApi.startAuthCalls.last()
        assertEquals("TestBank", call.aspspName)
        assertEquals("FI", call.aspspCountry)
        assertEquals("business", call.psuType)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        // Retry does not repeat linking — no link-accounts call fired.
        assertNull(vm.psuIdHash)
    }

    @Test
    fun nonFailureAuthProgressRestore_offersWorkingContinueWithStoredTriple() = runTest(testDispatcher) {
        // 6.3: non-failure auth_progress restore (authFailed == false) — the
        // restored screen is not a disabled dead end: "Continue to your bank"
        // initiates a fresh POST /api/auth with the stored bank triple.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
            authFailed = false,
            route = "auth_progress",
            onboardingStage = "auth_progress",
            stageBank = SelectedBank("TestBank", "FI", "personal"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertFalse(vm.authFailed)
        // No in-memory authRedirectUrl on cold boot — and no auto-start.
        assertNull(vm.authRedirectUrl)
        assertTrue(fakeApi.startAuthCalls.isEmpty())

        // Click: fresh POST /api/auth with the stored triple.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca-fresh")
        vm.retryAuth()
        advanceUntilIdle()
        assertEquals(1, fakeApi.startAuthCalls.size)
        val call = fakeApi.startAuthCalls.last()
        assertEquals("TestBank", call.aspspName)
        assertEquals("FI", call.aspspCountry)
        assertEquals("personal", call.psuType)
        assertEquals("https://bank.com/sca-fresh", vm.authRedirectUrl)
    }

    // ---------------------------------------------------------------
    // Skip-linking bank-list routing (persist-onboarding-view-position 6.4)
    // ---------------------------------------------------------------

    @Test
    fun bankSelection_alreadyLinkedBank_skipsLinking_routesStraightToAuthProgress() = runTest(testDispatcher) {
        // 6.4: selecting a bank whose {name, country} matches a linked_banks
        // entry routes directly to AuthProgress (the continueResumeWithBank
        // path) instead of LinkingProgress.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            linkedBanks = listOf(LinkedBank("LinkedBank", "FI"), LinkedBank("OtherBank", "DE")),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        val bank = Aspssp("LinkedBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("business")
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.linkAccounts()
        advanceUntilIdle()
        // Straight to AuthProgress — LinkingProgress skipped, no link-accounts call.
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertEquals(1, fakeApi.startAuthCalls.size)
        assertEquals("business", fakeApi.startAuthCalls.last().psuType)
    }

    @Test
    fun bankSelection_notLinkedBank_keepsLinkFirstPath() = runTest(testDispatcher) {
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            linkedBanks = listOf(LinkedBank("LinkedBank", "FI")),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        val bank = Aspssp("FreshBank", "DE", "BIC2", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()
        // Link-first path: LinkingProgress with the linking URL.
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertEquals("https://enablebanking.com/auth", vm.linkAuthorizationUrl)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    @Test
    fun bankSelection_emptyLinkedBanks_keepsLinkFirstForEverySelection() = runTest(testDispatcher) {
        // Unknown state (whitelist fetch failed → empty linked_banks): the
        // SPA never guesses a bank is linked — link-first for every selection.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            linkedBanks = emptyList(),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        // Even a bank that happens to be linked server-side goes link-first —
        // with empty linked_banks the match set is unknown.
        val bank = Aspssp("LinkedBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")
        fakeApi.nextLinkAccountsResult = LinkAccountsResult.Ok("https://enablebanking.com/auth", "hash123")
        vm.linkAccounts()
        advanceUntilIdle()
        assertEquals(OnboardingStep.LinkingProgress, vm.onboardingStep)
        assertTrue(fakeApi.startAuthCalls.isEmpty())
    }

    // ---------------------------------------------------------------
    // Navigate-first authorization boundary (unify-auth-flow 1.1 – 1.3)
    // ---------------------------------------------------------------

    @Test
    fun startAuth_navigateFirst_selectsAuthProgressSynchronouslyBeforeTheRequest() = runTest(testDispatcher) {
        // 1.1: the synchronous contract of the single boundary — on
        // INVOCATION (before the request coroutine runs) the stale redirect
        // is cleared and AuthProgress is selected; success performs NO
        // step transition (the URL only arms the already-displayed step).
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.startAuth("TestBank", "FI", "personal")
        // No runCurrent/advanceUntilIdle: the step selection is SYNCHRONOUS.
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        assertTrue(fakeApi.startAuthCalls.isEmpty())

        // Completion arms the URL WITHOUT changing the step.
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
        assertFalse(vm.isLoading)
        assertEquals(1, fakeApi.startAuthCalls.size)
    }

    @Test
    fun startAuth_navigateFirst_clearsStaleRedirectAndFailureState() = runTest(testDispatcher) {
        // 1.1: a stale armed redirect and a displayed in-session failure are
        // cleared synchronously at the new attempt, before the request.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)

        // First attempt ends in an immediate failure (arms the failure state).
        fakeApi.nextStartAuthResult = StartAuthResult.Error("provider down")
        vm.startAuth("TestBank", "FI", "personal")
        advanceUntilIdle()
        assertTrue(vm.authFailed)
        assertEquals("technical", vm.authErrorKind)

        // Second attempt: the failure state and any stale URL clear
        // synchronously on invocation, before the new request runs.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca-2")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.startAuth("TestBank", "FI", "personal")
        assertFalse(vm.authFailed)
        assertNull(vm.authError)
        assertNull(vm.authErrorKind)
        assertNull(vm.authRedirectUrl)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)

        advanceUntilIdle()
        assertEquals("https://bank.com/sca-2", vm.authRedirectUrl)
        assertFalse(vm.authFailed)
    }

    @Test
    fun startAuth_immediateFailure_mapsToInSessionTechnicalFailureState() = runTest(testDispatcher) {
        // 1.3: an immediate StartAuthResult.Error stays on AuthProgress as
        // the in-session technical failure state (the kind-based
        // AuthFailurePanel's input) — raw diagnostics land in authError
        // only, and linkError stays clear so no raw error text appears on
        // the step the user has already left.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        fakeApi.nextStartAuthResult = StartAuthResult.Error("Enable Banking sandbox unreachable")
        vm.startAuth("TestBank", "FI", "personal")
        advanceUntilIdle()

        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.authFailed)
        assertEquals("technical", vm.authErrorKind)
        assertEquals("Enable Banking sandbox unreachable", vm.authError)
        assertNull(vm.linkError, "the raw provider message must not surface as a link error")
        assertNull(vm.authRedirectUrl)
        assertFalse(vm.isLoading)
    }

    @Test
    fun startAuth_failureRetry_clearsFailureShowsSameInButtonWaitAndSucceeds() = runTest(testDispatcher) {
        // 1.3 (spec scenario "Retry from an immediate initiation failure keeps
        // the same contract"): retrying clears the displayed failure for the
        // duration of the new attempt (the same in-button wait, asserted here
        // as busy + no URL on the same step) and success arms the redirect
        // without returning to the originating step.
        val bank = Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        // Direct entry fails immediately.
        fakeApi.nextStartAuthResult = StartAuthResult.Error("temporary disruption")
        vm.startAuth("TestBank", "FI", "personal")
        advanceUntilIdle()
        assertTrue(vm.authFailed)

        // Retry (the AuthFailurePanel's forward action calls retryAuth with
        // the same bank triple): failure cleared, busy raised, same step.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca-retry")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.retryAuth()
        // runCurrent only: the request is in flight — the wait is visible on
        // the same step, no failure panel, no URL yet.
        runCurrent()
        assertFalse(vm.authFailed)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        // The request coroutine is suspended in its delay — exactly one
        // call so far (the failed first attempt); the retry call lands on
        // completion below with the same bank/PSU identity.
        assertEquals(1, fakeApi.startAuthCalls.size)

        advanceUntilIdle()
        assertEquals("https://bank.com/sca-retry", vm.authRedirectUrl)
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertFalse(vm.authFailed)
        // The bank/PSU identity is preserved on the retry call.
        assertEquals(2, fakeApi.startAuthCalls.size)
        assertEquals("TestBank", fakeApi.startAuthCalls.last().aspspName)
        assertEquals("FI", fakeApi.startAuthCalls.last().aspspCountry)
        assertEquals("personal", fakeApi.startAuthCalls.last().psuType)
    }

    @Test
    fun authRetryBank_fallsBackToCurrentBankListSelection_forFirstTimeEntries() = runTest(testDispatcher) {
        // 1.1/D2: with no re-auth bank and no stored stage bank, the shared
        // auth target resolves the current bank-list selection, so a
        // first-time add/onboarding entry has a mounted forward action while
        // its request is in flight.
        val bank = Aspssp("FirstBank", "DE", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")
        assertEquals(SelectedBank("FirstBank", "DE", "personal"), vm.authRetryBank)
        // No selection at all → no target (the transitional no-bank state
        // renders no forward action, exactly as before the change).
        val freshVm = AppViewModel(apiClient = fakeApi, now = ::virtualNow)
        assertNull(freshVm.authRetryBank)
        freshVm.dispose()
    }

    @Test
    fun sandboxSelection_requestSuspended_showsAuthProgressWaitAndKnownTarget() = runTest(testDispatcher) {
        // 1.2: while a sandbox-selection auth request is SUSPENDED,
        // AuthProgress is the visible step with the known auth target, busy
        // raised, and no redirect URL; after success the SAME step holds the
        // armed URL.
        // In-session SANDBOX environment via the registration selection.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertEquals("SANDBOX", vm.registrationEnvironment)

        val bank = Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("personal")

        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://sandbox/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.linkAccounts()
        // runCurrent only — the request is suspended in its delay.
        runCurrent()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("SandboxBank", "DE", "personal"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        assertEquals(0, fakeApi.linkAccountsCallCount)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://sandbox/sca", vm.authRedirectUrl)
        assertFalse(vm.isLoading)
    }

    @Test
    fun alreadyLinkedSelection_requestSuspended_showsAuthProgressWaitAndKnownTarget() = runTest(testDispatcher) {
        // 1.2: the already-linked plain-list selection path shows the same
        // AuthProgress wait while its request is suspended.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = false,
            authCompleted = false,
            authError = null,
            selectedBank = null,
            route = "bank_selection",
            linkedBanks = listOf(LinkedBank("LinkedBank", "FI")),
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)

        val bank = Aspssp("LinkedBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L)
        vm.selectAspsp(bank)
        vm.selectPsuType("business")

        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.linkAccounts()
        runCurrent()
        // While suspended: AuthProgress with the known target, busy, no URL,
        // no linking call.
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("LinkedBank", "FI", "business"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)
        assertEquals(0, fakeApi.linkAccountsCallCount)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun resumeContinuation_requestSuspended_showsAuthProgressWaitAndKnownTarget() = runTest(testDispatcher) {
        // 1.2: the resume-card continuation shows the same AuthProgress wait
        // while its request is suspended.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingStatus = OnboardingStatus(enableBankingConfigured = true, appState = "active")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = null,
            selectedBank = SelectedBank("TestBank", "FI", null),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal", "business"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertTrue(vm.isResumeMode)
        vm.selectPsuType("business")

        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.continueResumeWithBank()
        runCurrent()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("TestBank", "FI", "business"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun reAuthorization_requestSuspended_showsAuthProgressWaitWithReAuthTarget() = runTest(testDispatcher) {
        // 1.2: re-authorization already navigated first before the change;
        // the pinning asserts the same wait contract now holds through the
        // centralized boundary: while suspended, AuthProgress with the
        // re-auth bank as target, busy, no URL; success arms the URL.
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.startReauthorizationFlow(
            BankData(
                bankName = "Nordea",
                bankCountry = "FI",
                logo = null,
                validUntil = null,
                syncState = "fresh",
                lastSyncAt = null,
                lastSuccessAt = null,
                accounts = emptyList(),
                consentBroken = false,
                psuType = "personal",
            ),
        )
        runCurrent()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals(SelectedBank("Nordea", "FI", "personal"), vm.authRetryBank)
        assertTrue(vm.isLoading)
        assertNull(vm.authRedirectUrl)

        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertEquals("https://bank.com/sca", vm.authRedirectUrl)
    }

    @Test
    fun callbackOriginatedFailure_coldBootRestore_startsNoAuthRequestAutomatically() = runTest(testDispatcher) {
        // 1.3: a callback-originated failure cold-boots to AuthProgress
        // (display-before-clear) and still starts NO request automatically —
        // the no-auto-start rule survives the in-session failure mapping.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = OnboardingState(
            requiresRelogin = false,
            linkingCompleted = true,
            authCompleted = false,
            authError = "bank reported an error",
            authErrorKind = "technical",
            authFailed = true,
            authorizationId = "auth-123",
            selectedBank = SelectedBank("TestBank", "FI", null),
            route = "auth_progress",
            onboardingStage = "auth_progress",
            stageBank = SelectedBank("TestBank", "FI", "personal"),
        )
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("TestBank", "FI", "BIC1", null, listOf("personal"), 86400L))
        )
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertTrue(vm.authFailed)
        assertTrue(fakeApi.startAuthCalls.isEmpty(), "cold-boot restore must not auto-start POST /api/auth")
        assertNull(vm.authRedirectUrl)
    }

    @Test
    fun sandboxDirectEntry_resolvedSelectedBank_isNotCatalogGated() = runTest(testDispatcher) {
        // 2.2/D5: a sandbox bank already selected from the loaded catalog is
        // immediately resolvable and is NOT artificially gated — the
        // direct-entry wait rides the forward button without the catalog
        // holdback, exactly like the re-auth path after its prefetch lands.
        fakeApi.nextStartResult = StartResult.Success(state = "state-abc", redirectUrl = "https://example.com/cb")
        fakeApi.waitStatusSequence = listOf(WaitStatus.Complete)
        vm.startOnboarding("admin@example.com")
        advanceUntilIdle()
        fakeApi.nextCompleteResult = CompleteResult(success = true, active = true, error = null)
        vm.submitRegistration(
            environment = "SANDBOX",
            redirectUrl = "https://example.com/cb",
            productionOverrides = null,
        )
        advanceUntilIdle()
        assertEquals("SANDBOX", vm.registrationEnvironment)

        // Catalog loaded, bank selected → resolvable → no gating while the
        // direct-entry auth request is in flight.
        fakeApi.nextAspspsResult = AspspsResult.Ok(
            listOf(Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L))
        )
        vm.loadAspsps()
        advanceUntilIdle()
        vm.selectAspsp(Aspssp("SandboxBank", "DE", "BIC1", null, listOf("personal"), 86400L))

        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://sandbox/sca")
        fakeApi.startAuthCallDelayMs = 1_000L
        vm.linkAccounts()
        runCurrent()
        assertEquals(OnboardingStep.AuthProgress, vm.onboardingStep)
        assertFalse(
            authProgressSandboxGatingActive(vm),
            "a resolved selected bank must not be catalog-gated on the direct-entry path",
        )
        assertTrue(vm.isLoading)

        advanceUntilIdle()
        assertEquals("https://sandbox/sca", vm.authRedirectUrl)
    }

    // 2.2 note: the remaining D10/D5 sandbox pins — unresolved bank gates
    // only while the catalog is Loading, catalog Error/null releases to the
    // documentation fallback, gating is inert outside SANDBOX, and the
    // synchronous popup opening in the explicit Continue/retry click
    // handlers — are unchanged by this change and remain covered by
    // authProgressSandboxGating_activeWhileCatalogInFlight /
    // _releasesOnCatalogError / _inertOutsideSandbox plus the rendered
    // click-handler wiring (authProgressSandboxBank resolves a bank-list
    // selection directly, so a selection can never be "unresolved": the
    // direct-entry path with a selected bank is never catalog-gated).

    // ---------------------------------------------------------------
    // Manual refresh cooldown (refresh affordance spec)
    // ---------------------------------------------------------------

    @Test
    fun triggerRefresh_accepted_armsCooldownImmediately() = runTest(testDispatcher) {
        // The server anchors its debounce at the run's START — the local
        // cooldown window must be armed at trigger time, not when the run
        // completes, so the control never returns to clickable inside the
        // debounce window.
        fakeApi.nextSyncTriggerResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        // The sync-in-flight poll reports completion on its first tick so the
        // poll loop exits — runTest's post-body drain would otherwise spin
        // forever on the infinite-by-design poll loop.
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.triggerRefresh()
        advanceTimeBy(100L) // let the trigger call itself complete
        assertTrue(vm.refreshRequested)
        assertEquals(AppViewModel.MANUAL_REFRESH_COOLDOWN_SECONDS, vm.refreshCooldownSeconds)
        // Flush the poll tick so the loop exits inside the test body; the
        // cooldown timer then drains (bounded 60 ticks) in the post-body idle.
        advanceTimeBy(3000L)
        assertFalse(vm.refreshRequested)
    }

    @Test
    fun triggerRefresh_cooldownTicksToZeroAndClears() = runTest(testDispatcher) {
        fakeApi.nextSyncTriggerResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        // The sync-in-flight poll reports completion (sync_in_progress=false)
        // on its first tick — the poll loop then exits by itself.
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.triggerRefresh()
        advanceTimeBy(100L) // let the trigger call itself complete
        // First poll tick: the run reports complete → refreshRequested
        // clears, but the cooldown window (armed at trigger time) keeps the
        // control visibly disabled.
        advanceTimeBy(3000L)
        assertFalse(vm.refreshRequested)
        val remaining = vm.refreshCooldownSeconds
        assertTrue(remaining != null && remaining > 0)
        // Tick the window down to zero — the cooldown clears and the control
        // returns to idle/clickable. (advanceTimeBy only: the accounts poll
        // loop is infinite-by-design and advanceUntilIdle would never settle.)
        advanceTimeBy(AppViewModel.MANUAL_REFRESH_COOLDOWN_SECONDS * 1000L + 2000L)
        assertNull(vm.refreshCooldownSeconds)
    }

    @Test
    fun triggerRefresh_serverCooldownResponse_armsServerWindow() = runTest(testDispatcher) {
        // Click inside a window the SPA didn't arm (e.g. login-triggered
        // sync): the server responds with its remaining window — the control
        // renders the cooldown presentation for exactly that long.
        fakeApi.nextSyncTriggerResult = SyncTriggerResult(started = false, coalesced = false, cooldownRemainingSeconds = 42L)
        vm.triggerRefresh()
        // No poll is armed (started=false), so idling is safe; the 42-tick
        // cooldown timer runs to its end under virtual time.
        advanceUntilIdle()
        assertFalse(vm.refreshRequested)
    }

    // ---------------------------------------------------------------
    // Settings tab navigation (bank-connection-management 4.2/10.2)
    // ---------------------------------------------------------------

    @Test
    fun openSettingsTab_switchesClientSideWithoutServerRoundTrip() = runTest(testDispatcher) {
        // Pure client-side switch (spec: app-navigation — "no page reload
        // and no server round-trip"): currentScreen changes with NO fetch
        // fired by the switch itself; the Settings screen's own entry
        // effect handles stale-while-revalidate when data is missing.
        vm.openSettingsTab()
        advanceUntilIdle()
        assertEquals(Screen.Settings, vm.currentScreen)
        assertEquals(0, fakeApi.accountsDataCallCount)
    }

    @Test
    fun openDashboardTab_switchesBackWithoutServerCall() = runTest(testDispatcher) {
        // The reverse tab switch is a pure state change — no fetch.
        vm.openSettingsTab()
        advanceUntilIdle()
        vm.openDashboardTab()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
        assertEquals(0, fakeApi.accountsDataCallCount)
    }

    @Test
    fun chromeFreeSurfaces_neverRenderSettingsAsRoute() = runTest(testDispatcher) {
        // The resolver NEVER routes to Settings (spec: app-navigation —
        // reachable only via the tab bar). Every cold-boot route lands on
        // the resolver's destination; a dashboard-route state leaves the
        // screen at Dashboard, never Settings.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState()
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    // ---------------------------------------------------------------
    // Remove-connection flow (bank-connection-management 6.1/10.2)
    // ---------------------------------------------------------------

    private fun connectedBank(
        name: String = "Demo Bank",
        accounts: List<AccountData> = listOf(
            AccountData(
                id = 1L,
                name = "Checking",
                iban = "DE89370400440532013000",
                currency = "EUR",
                balanceAmount = "100.00",
                balanceCurrency = "EUR",
                balanceType = "closingBooked",
                referenceDate = null,
                fetchedAt = 100L,
            ),
        ),
    ): BankData = BankData(
        bankName = name,
        bankCountry = "DE",
        logo = null,
        validUntil = "2999-01-01T00:00:00Z",
        syncState = "fresh",
        lastSyncAt = 50L,
        lastSuccessAt = 50L,
        accounts = accounts,
        consentBroken = false,
        psuType = "personal",
    )

    @Test
    fun requestRemoveConnection_opensDialogWithoutServerCall() = runTest(testDispatcher) {
        val bank = connectedBank()
        vm.requestRemoveConnection(bank)
        advanceUntilIdle()
        assertEquals("Demo Bank" to "DE", vm.removeDialogBank)
        assertTrue(fakeApi.removeConnectionCalls.isEmpty())
    }

    @Test
    fun confirmRemoveConnection_successRefreshesAndClearsDialog() = runTest(testDispatcher) {
        // Success (eb_deleted=true): the dialog closes, the data refreshes,
        // no caveat renders.
        fakeApi.nextRemoveConnectionResult = RemoveConnectionResult.Ok(
            removed = true,
            ebDeleted = true,
            validUntil = null,
        )
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.requestRemoveConnection(connectedBank())
        vm.confirmRemoveConnection()
        advanceUntilIdle()
        assertNull(vm.removeDialogBank)
        assertNull(vm.removeCaveat)
        assertEquals(1, fakeApi.removeConnectionCalls.size)
        assertTrue(fakeApi.accountsDataCallCount >= 1)
    }

    @Test
    fun confirmRemoveConnection_ebFailureStillRemoves_withHonestCaveatLine() = runTest(testDispatcher) {
        // eb_deleted=false (D7): the removal still happened locally — the
        // honest one-line caveat renders with the consent-expiry date.
        fakeApi.nextRemoveConnectionResult = RemoveConnectionResult.Ok(
            removed = true,
            ebDeleted = false,
            validUntil = "2027-01-15T00:00:00Z",
        )
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.requestRemoveConnection(connectedBank())
        vm.confirmRemoveConnection()
        advanceUntilIdle()
        assertNull(vm.removeDialogBank)
        val caveat = vm.removeCaveat
        assertNotNull(caveat)
        assertTrue(caveat.startsWith("The connection is removed from BankTeller."))
        assertTrue(caveat.contains("your bank's own portal can revoke it sooner"))
        assertFalse(caveat.contains("until it expires")) // a real date rendered
    }

    @Test
    fun confirmRemoveConnection_notFoundResyncsConnectionsState() = runTest(testDispatcher) {
        // 404 (stale SPA state / double remove): honest error + re-sync —
        // the dialog closes and the honest error line renders in the
        // connections section (visible without the dialog), with the
        // connections state refreshed from the server's truth.
        fakeApi.nextRemoveConnectionResult = RemoveConnectionResult.NotFound
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.requestRemoveConnection(connectedBank())
        vm.confirmRemoveConnection()
        advanceUntilIdle()
        assertNull(vm.removeDialogBank) // closed — the bank is already gone
        assertEquals(
            "This bank is no longer connected. Your list has been refreshed.",
            vm.settingsError,
        )
        assertTrue(fakeApi.accountsDataCallCount >= 1)
    }

    @Test
    fun dismissRemoveDialog_cancelsWithoutServerCall() = runTest(testDispatcher) {
        vm.requestRemoveConnection(connectedBank())
        vm.dismissRemoveDialog()
        advanceUntilIdle()
        assertNull(vm.removeDialogBank)
        assertTrue(fakeApi.removeConnectionCalls.isEmpty())
    }

    // ---------------------------------------------------------------
    // Missing-accounts dialog state machine (6.2/10.2)
    // ---------------------------------------------------------------

    private fun missingAccount(
        id: Long,
        name: String? = "Old account",
        iban: String? = "DE89370400440532013000",
        newlyMissing: Boolean = true,
    ): MissingAccount = MissingAccount(id = id, name = name, iban = iban, newlyMissing = newlyMissing)

    @Test
    fun refreshAccounts_stashesOneShotMissingAccountsSignal() = runTest(testDispatcher) {
        // The signal arrives on exactly ONE fetch and reverts to null —
        // the stash captures it on ANY accounts fetch (D14). No re-auth
        // flow active → the stashed bank name is null (the dialog copy
        // degrades by dropping the "at X" clause).
        val withSignal = AccountsData(
            banks = listOf(connectedBank()),
            syncInProgress = false,
            missingAccounts = listOf(missingAccount(7L)),
        )
        val withoutSignal = withSignal.copy(missingAccounts = emptyList())
        fakeApi.accountsDataSequence = listOf(withSignal, withoutSignal)
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(MissingAccountsSignal(listOf(missingAccount(7L)), bankName = null), vm.missingAccountsSignal)
        // A second fetch without the signal does NOT clear the stash —
        // only the dialog's actions consume it.
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(MissingAccountsSignal(listOf(missingAccount(7L)), bankName = null), vm.missingAccountsSignal)
    }

    @Test
    fun refreshAccounts_stashesReAuthBankNameWithTheSignal() = runTest(testDispatcher) {
        // The dialog renders the BANK of the re-authorization: the signal
        // items carry no bank, so the flow bank (reAuthBank — the flow the
        // user just completed) is captured AT STASH TIME and rides with
        // the stash (the redirect/cold boot wipes the flow state before
        // the dialog renders).
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(connectedBank())
        advanceUntilIdle()
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                missingAccounts = listOf(missingAccount(7L)),
            ),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        val signal = vm.missingAccountsSignal
        assertNotNull(signal)
        assertEquals("Demo Bank", signal.bankName)
        assertEquals(listOf(missingAccount(7L)), signal.accounts)
    }

    @Test
    fun refreshAccounts_signalBankNameFromTheServer_beatsTheClientStash() = runTest(testDispatcher) {
        // The real re-auth path (13.3/F4): the bank redirect cold-boots
        // the SPA and wipes the client reAuthBank stash — the dialog's
        // "at {bank}" copy can only come from the SERVER-side signal
        // field. When the payload carries it, it WINS over any (stale or
        // live) client stash; the client stash remains the null-fallback
        // for a pre-change server (the previous test).
        val withServerName = AccountsData(
            banks = listOf(connectedBank()),
            syncInProgress = false,
            missingAccounts = listOf(missingAccount(7L)),
            missingAccountsBankName = "Demo Bank",
        )
        fakeApi.accountsDataSequence = listOf(withServerName)
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals("Demo Bank", vm.missingAccountsSignal?.bankName)
        // The server name wins even when a client stash is LIVE: the
        // payload's signal is the authoritative source (a stale client
        // stash must never override the server's one-shot truth).
        val otherBank = BankData(
            bankName = "Other Bank",
            bankCountry = "DE",
            logo = null,
            validUntil = null,
            syncState = "fresh",
            lastSyncAt = null,
            lastSuccessAt = null,
            accounts = emptyList(),
        )
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.com/sca")
        vm.startReauthorizationFlow(otherBank)
        advanceUntilIdle()
        fakeApi.accountsDataSequence = listOf(
            withServerName.copy(missingAccounts = listOf(missingAccount(8L))),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(
            MissingAccountsSignal(listOf(missingAccount(8L)), bankName = "Demo Bank"),
            vm.missingAccountsSignal,
        )
    }

    @Test
    fun refreshAccounts_secondSignalReplacesTheStashedFirst() = runTest(testDispatcher) {
        // The 12.8C walkthrough sequence: a SECOND re-authorization
        // produced a second one-shot signal while the flow continued —
        // the stash is a REPLACEMENT, not a merge. The LATEST detection's
        // account set is the dialog's truth: a stale account from the
        // first signal never lingers in the stash (the dialog would
        // otherwise offer to act on data the server no longer reports).
        val firstDetection = AccountsData(
            banks = listOf(connectedBank()),
            syncInProgress = false,
            missingAccounts = listOf(missingAccount(7L)),
        )
        val secondDetection = AccountsData(
            banks = listOf(connectedBank()),
            syncInProgress = false,
            missingAccounts = listOf(missingAccount(8L), missingAccount(9L, newlyMissing = false)),
        )
        fakeApi.accountsDataSequence = listOf(firstDetection, secondDetection)
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(MissingAccountsSignal(listOf(missingAccount(7L)), bankName = null), vm.missingAccountsSignal)
        // The second detection REPLACES the stash: account 7 (the first
        // signal's account) is GONE — not merged in.
        vm.refreshAccounts()
        advanceUntilIdle()
        assertEquals(
            MissingAccountsSignal(
                accounts = listOf(missingAccount(8L), missingAccount(9L, newlyMissing = false)),
                bankName = null,
            ),
            vm.missingAccountsSignal,
        )
    }

    @Test
    fun keepMissingAccounts_closesDialogWithoutServerCall() = runTest(testDispatcher) {
        // "Keep as local copy" (D8): PRIMARY action — no server call; the
        // keep is already the effective state.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                missingAccounts = listOf(missingAccount(7L)),
            ),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        vm.keepMissingAccounts()
        advanceUntilIdle()
        assertNull(vm.missingAccountsSignal)
        assertTrue(fakeApi.deleteLocalAccountsCalls.isEmpty())
    }

    @Test
    fun deleteMissingAccounts_deletesNewlyMissingOnly_thenRefreshes() = runTest(testDispatcher) {
        // "Delete newly missing data" (D8/D14, task 11.12 scope): the
        // deletion endpoint receives ONLY the newlyMissing == true ids —
        // the already-kept local copies are never in the deletion set (a
        // prior keep decision is a standing choice no later dialog
        // re-makes; intent principle).
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                missingAccounts = listOf(missingAccount(7L), missingAccount(8L, newlyMissing = false)),
            ),
            AccountsData(banks = emptyList(), syncInProgress = false),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        fakeApi.nextDeleteLocalAccountsResult = listOf(7L)
        vm.deleteMissingAccounts()
        advanceUntilIdle()
        assertEquals(listOf(listOf(7L)), fakeApi.deleteLocalAccountsCalls, "only the newly missing id is in the deletion set")
        assertNull(vm.missingAccountsSignal)
        assertTrue(fakeApi.accountsDataCallCount >= 2)
    }

    @Test
    fun deleteMissingAccounts_failureKeepsDialogOpenWithInDialogError() = runTest(testDispatcher) {
        // A failed deletion keeps the stashed signal (dialog open,
        // retryable) — and the failure surfaces IN THE DIALOG (F4): the
        // dialog renders on the dashboard, so the error rides the
        // dialog's own slot (missingAccountsError), never the
        // settings-surface slot that would be invisible there.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                missingAccounts = listOf(missingAccount(7L)),
            ),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        fakeApi.nextDeleteLocalAccountsResult = null // request failure
        vm.deleteMissingAccounts()
        advanceUntilIdle()
        assertNotNull(vm.missingAccountsSignal)
        assertEquals(
            "The accounts could not be deleted just now. Please try again.",
            vm.missingAccountsError,
        )
        assertNull(vm.settingsError) // the Settings-surface slot stays clean
        // Retry starts clean, and closing (keep) clears both the signal
        // and the error.
        vm.deleteMissingAccounts()
        advanceUntilIdle()
        assertEquals(
            "The accounts could not be deleted just now. Please try again.",
            vm.missingAccountsError,
        )
        vm.keepMissingAccounts()
        advanceUntilIdle()
        assertNull(vm.missingAccountsSignal)
        assertNull(vm.missingAccountsError)
    }

    @Test
    fun deleteMissingAccounts_retryAfterFailureSucceedsAndClosesTheDialog() = runTest(testDispatcher) {
        // The 12.8C walkthrough's unpinned path: a failed deletion keeps
        // the dialog open with the in-dialog error (F4); the user RETRIES
        // and the second call SUCCEEDS — the dialog closes (signal and
        // error cleared), the accounts refresh, and the retry re-sent the
        // SAME newlyMissing-filtered id set (the deletion scope is
        // identical on every attempt — a retry never widens the scope).
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                missingAccounts = listOf(missingAccount(7L), missingAccount(10L, newlyMissing = false)),
            ),
            // The refresh that follows the successful retry consumes this.
            AccountsData(banks = emptyList(), syncInProgress = false),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        assertNotNull(vm.missingAccountsSignal)
        // Sequential delete results: attempt 1 fails (null entry — the
        // same request-failure mechanics as the F4 test), attempt 2
        // succeeds.
        fakeApi.deleteLocalAccountsResultSequence = listOf(null, listOf(7L))
        vm.deleteMissingAccounts()
        advanceUntilIdle()
        // The failure state: dialog open, in-dialog error set, one
        // deletion attempt recorded (only the newly missing id).
        assertNotNull(vm.missingAccountsSignal)
        assertEquals(
            "The accounts could not be deleted just now. Please try again.",
            vm.missingAccountsError,
        )
        assertEquals(listOf(listOf(7L)), fakeApi.deleteLocalAccountsCalls)
        // The retry succeeds: dialog closed, error cleared, refresh ran.
        vm.deleteMissingAccounts()
        advanceUntilIdle()
        assertNull(vm.missingAccountsSignal)
        assertNull(vm.missingAccountsError)
        // Exactly two deletion calls, both carrying the SAME
        // newlyMissing-filtered set (account 10 — already kept — is in
        // NEITHER).
        assertEquals(listOf(listOf(7L), listOf(7L)), fakeApi.deleteLocalAccountsCalls)
        assertTrue(fakeApi.accountsDataCallCount >= 2)
    }

    @Test
    fun deleteLocalAccount_singleIdDeletionThenRefresh() = runTest(testDispatcher) {
        // The inline extra-small danger delete (D5/D9): single-id deletion
        // via the same endpoint, then a refresh.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = false),
            AccountsData(banks = emptyList(), syncInProgress = false),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        fakeApi.nextDeleteLocalAccountsResult = listOf(3L)
        vm.deleteLocalAccount(3L)
        advanceUntilIdle()
        assertEquals(listOf(listOf(3L)), fakeApi.deleteLocalAccountsCalls)
        assertNull(vm.settingsError)
    }

    // ---------------------------------------------------------------
    // Local-copy deletion confirmation dialog (task 11.3 — one-click
    // deletion never happens)
    // ---------------------------------------------------------------

    private fun localCopyAccount(id: Long = 3L, name: String = "Salary account"): AccountData =
        AccountData(
            id = id,
            name = name,
            iban = "DE89370400440532013000",
            currency = "EUR",
            balanceAmount = "100.00",
            balanceCurrency = "EUR",
            balanceType = "closingBooked",
            referenceDate = null,
            fetchedAt = 100L,
            inConsent = 0L,
        )

    @Test
    fun inlineDelete_opensTheDialogWithoutDeleting() = runTest(testDispatcher) {
        // Task 11.3 ruling: ONE-CLICK DELETION NEVER HAPPENS — the inline
        // affordance opens the confirmation dialog; no server call fires.
        val account = localCopyAccount()
        vm.requestDeleteLocalAccount(account)
        advanceUntilIdle()
        assertEquals(3L, vm.deleteDialogAccount?.id)
        assertTrue(fakeApi.deleteLocalAccountsCalls.isEmpty())
    }

    @Test
    fun deleteDialog_confirmDeletesViaTheSingleAccountPathThenCloses() = runTest(testDispatcher) {
        // Confirm → the existing single-account deletion path → refresh;
        // the dialog closes on success (the account + its balances are
        // gone everywhere).
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = false),
            AccountsData(banks = emptyList(), syncInProgress = false),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        vm.requestDeleteLocalAccount(localCopyAccount())
        fakeApi.nextDeleteLocalAccountsResult = listOf(3L)
        vm.confirmDeleteLocalAccount()
        advanceUntilIdle()
        assertEquals(listOf(listOf(3L)), fakeApi.deleteLocalAccountsCalls)
        assertNull(vm.deleteDialogAccount)
        assertNull(vm.settingsError)
    }

    @Test
    fun deleteDialog_failureKeepsTheDialogOpen() = runTest(testDispatcher) {
        // A failed deletion keeps the dialog open (honest error, retryable)
        // — the destructive gate has not passed.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = false),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        vm.requestDeleteLocalAccount(localCopyAccount())
        fakeApi.nextDeleteLocalAccountsResult = null // request failure
        vm.confirmDeleteLocalAccount()
        advanceUntilIdle()
        assertEquals(listOf(listOf(3L)), fakeApi.deleteLocalAccountsCalls)
        assertNotNull(vm.deleteDialogAccount)
        assertEquals(
            "The account could not be deleted just now. Please try again.",
            vm.settingsError,
        )
    }

    @Test
    fun deleteDialog_cancelClosesWithoutDeleting() = runTest(testDispatcher) {
        // Cancel/dismiss: closes the dialog; no server call, no error.
        vm.requestDeleteLocalAccount(localCopyAccount())
        vm.dismissDeleteDialog()
        advanceUntilIdle()
        assertNull(vm.deleteDialogAccount)
        assertTrue(fakeApi.deleteLocalAccountsCalls.isEmpty())
        assertNull(vm.settingsError)
    }

    // ---------------------------------------------------------------
    // Zero-account notice gating (8.1/10.2)
    // ---------------------------------------------------------------

    @Test
    fun zeroAccountNotice_firesOnFirstConnectionOnly() = runTest(testDispatcher) {
        // The REAL first-connection sequence (13.1(d), re-keyed from the
        // impossible fabricated states): the auth callback's merge sets
        // the one-shot first_connection_import signal → the redirect cold
        // boot's STATE READ consumes it (BEFORE any import starts —
        // pending_initial_import arms the import step from the same
        // read) → the import completes with the ONLY bank sharing zero
        // accounts → the notice arms and holds the import step composed;
        // NO routing gating (the connection is stored).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        // The genuine first connection's state read: the one-shot
        // first_connection_import=true rides the response (consumed by
        // this read), and the MARKER is ALREADY true — flipped inside
        // the merge transaction before this read — which is exactly why
        // the signal, not the marker, keys the detection. (The import
        // step itself is armed below, as on the real path where the
        // same read's pending_initial_import one-shot triggers it.)
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = true, firstConnectionImport = true)
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(true, vm.firstConnectionImport)
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L) // first poll tick
        runCurrent()
        assertNotNull(vm.zeroAccountNoticeBank)
        assertEquals("Demo Bank", vm.zeroAccountNoticeBank?.bankName)
        // The notice holds the ImportStep overlay composed on the dashboard
        // surface (DashboardScreen keys the overlay on importInProgress ||
        // importFailed || zeroAccountNoticeBank != null).
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun importStep_transactionPartFailure_scopesRetryToFailedPart() = runTest(testDispatcher) {
        // Task 7.1 (transaction-sync): the combined import's partial
        // failure — balances imported, transaction hoover failed — keeps
        // the import step in its failure presentation naming ONLY the
        // transaction part, and the retry request carries retry_parts =
        // ["transaction"] so the server re-runs only the failed part.
        // (The checkAuth route is established first — the ViewModel starts
        // at Loading until an auth state read routes it, same as the other
        // import-step tests.)
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        vm.checkAuth()
        advanceUntilIdle()
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank()),
                syncInProgress = false,
                initialImport = InitialImportStatus(
                    balance = InitialImportPart(status = "success"),
                    transaction = InitialImportPart(status = "error"),
                ),
            ),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L) // first poll tick: sync done, parts reported
        runCurrent()
        assertTrue(vm.importFailed)
        assertEquals(setOf("transaction"), vm.importFailedParts)
        assertEquals(Screen.Dashboard, vm.currentScreen)

        // The retry scopes to the failed part only (the fake captures the
        // scoping; the run re-triggers with a fresh full-import result).
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        vm.retryInitialImport()
        advanceUntilIdle()
        assertEquals(setOf("transaction"), fakeApi.lastImportRetryParts)
    }

    @Test
    fun zeroAccountNotice_neverFiresWhenOtherBanksExist() = runTest(testDispatcher) {
        // Add-mode import on a running system (D11): a zero-account bank
        // beside a working bank never arms the notice.
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(
                    connectedBank(name = "Working Bank"),
                    connectedBank(name = "Empty Bank", accounts = emptyList()),
                ),
                syncInProgress = false,
            ),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNull(vm.zeroAccountNoticeBank)
    }

    @Test
    fun zeroAccountNotice_neverFiresWithAccounts() = runTest(testDispatcher) {
        // A first connection WITH accounts never arms the notice.
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNull(vm.zeroAccountNoticeBank)
    }

    @Test
    fun zeroAccountNotice_neverFiresInAddMode_evenAsTheOnlyBank() = runTest(testDispatcher) {
        // Task 11.7b — add-mode-after-remove edge: the only previously
        // connected bank was removed and a NEW zero-account bank is
        // connected through the add-flow. The payload shape (single bank,
        // zero accounts) matches the onboarding first connection, but the
        // spec's "SHALL NOT fire in add-mode" rules the notice out — the
        // mode flag (still live in-session here) suppresses it, and the
        // import completes WITHOUT navigation (the standing empty state
        // carries the presentation once the user surfaces on the
        // dashboard).
        vm.startAddBankFlow()
        advanceUntilIdle()
        assertTrue(vm.isAddMode)
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(name = "New Bank", accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        // NO notice (mode-gated) — and the import completed without
        // navigating: the import step is a backgroundable process
        // (app-navigation: no auto-continue), so the user stays wherever
        // they are — here the add-mode wizard surface the import was
        // started from. The dashboard's standing empty state carries the
        // presentation once the user surfaces there.
        assertNull(vm.zeroAccountNoticeBank)
        assertFalse(vm.importInProgress)
        assertEquals(Screen.Onboarding, vm.currentScreen)
    }

    @Test
    fun zeroAccountNotice_everOnboardedReconnect_signalFalse_neverFires() = runTest(testDispatcher) {
        // 13.1(d)'s remove-all-then-reconnect shape (re-keyed from the
        // marker-only encoding): a user who completed onboarding removes
        // their only bank and reconnects one returning zero accounts.
        // The cold boot's state read carries the one-shot signal FALSE
        // (the merge was NOT a first connection — 0→1 was already
        // consumed) and the marker TRUE. The signal truth rules the
        // notice out; the import routes normally and the dashboard's
        // standing empty state carries the presentation.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = true, firstConnectionImport = false)
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(false, vm.firstConnectionImport)
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(name = "Reconnected Bank", accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNull(vm.zeroAccountNoticeBank)
        assertFalse(vm.importInProgress)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun zeroAccountNotice_prechangeServer_signalAbsent_fallsBackToTheMarkerChain() = runTest(testDispatcher) {
        // 13.1(d)'s transitional-tolerance shape: a server predating the
        // change omits first_connection_import (null) — the 11.13/F7
        // marker chain applies unchanged. The marker TRUE (an
        // ever-onboarded user) rules the notice out exactly as before;
        // the marker is the pre-change key, the signal only overrides it
        // when the server reports one.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = true, firstConnectionImport = null)
        vm.checkAuth()
        advanceUntilIdle()
        assertNull(vm.firstConnectionImport)
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(name = "Reconnected Bank", accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNull(vm.zeroAccountNoticeBank)
        assertFalse(vm.importInProgress)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun firstConnectionImportSignal_stashedOnTheStateRead_andToleratesAbsence() = runTest(testDispatcher) {
        // The one-shot signal rides the state response: stashed on the
        // cold boot's read (checkAuth → checkOnboardingStatus), and
        // ABSENT on a server predating the change → null (never a
        // guessed boolean). The marker keeps its routing role unchanged.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = true, firstConnectionImport = true)
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(true, vm.firstConnectionImport)
        assertEquals(true, vm.everOnboarded)
        // A later read WITHOUT the signal (the one-shot was consumed by
        // the first read) → false on a post-change server: a subsequent
        // import in the same session is never a first connection.
        fakeApi.onboardingStateSequence = listOf(dashboardRouteState(everOnboarded = true, firstConnectionImport = false))
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(false, vm.firstConnectionImport)
        // Absence (a pre-change server) → null, not a guess.
        fakeApi.onboardingStateSequence = listOf(dashboardRouteState(everOnboarded = true, firstConnectionImport = null))
        vm.checkAuth()
        advanceUntilIdle()
        assertNull(vm.firstConnectionImport)
    }

    @Test
    fun zeroAccountNotice_firstConnectionSignalTrue_firesOnTheGenuineFirstConnection() = runTest(testDispatcher) {
        // RE-KEYED (13.1(d)): the old name
        // (zeroAccountNotice_everOnboardedMarkerFalse_...) fabricated
        // everOnboarded=false POST-merge — a state the server cannot
        // produce (the marker flips to true INSIDE the merge transaction,
        // before the redirect cold boot's state read; that unreachability
        // was review F1's finding). The genuine first connection is keyed
        // on the one-shot SIGNAL: first_connection_import=true (consumed
        // by the state read), marker already true. The notice fires
        // exactly as before — the signal truth is the key, not the
        // marker.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = true, firstConnectionImport = true)
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(true, vm.firstConnectionImport)
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNotNull(vm.zeroAccountNoticeBank)
        assertEquals("Demo Bank", vm.zeroAccountNoticeBank?.bankName)
    }

    @Test
    fun everOnboardedMarker_stashedOnEveryStateRead_andToleratesAbsence() = runTest(testDispatcher) {
        // The marker rides the state response: stashed on a cold boot
        // (checkAuth → checkOnboardingStatus), refreshed on each read,
        // and ABSENT on a server predating the change → null (the
        // pre-change tolerance — never a guessed boolean).
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState(everOnboarded = false)
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(false, vm.everOnboarded)
        // A later read refreshes the marker (remove-all-then-reconnect:
        // the server now reports true — the marker persists per the
        // backend contract, but the stash follows the response truth).
        fakeApi.onboardingStateSequence = listOf(dashboardRouteState(everOnboarded = true))
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals(true, vm.everOnboarded)
        // Absence (a pre-change server) → null, not a guess.
        fakeApi.onboardingStateSequence = listOf(dashboardRouteState(everOnboarded = null))
        vm.checkAuth()
        advanceUntilIdle()
        assertNull(vm.everOnboarded)
    }

    @Test
    fun zeroAccountNotice_neverFiresWhenMissingAccountsReported_dialogInstead() = runTest(testDispatcher) {
        // SUPPRESSION (D11 vs D8/D14): a re-authorization narrowing to zero
        // accounts produces the same payload SHAPE (single bank, zero
        // accounts) — but the narrowing case is covered by the
        // missing-accounts dialog. The same fetch stashes the signal, so
        // the dialog state renders and the notice never arms.
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(connectedBank(accounts = emptyList())),
                syncInProgress = false,
                missingAccounts = listOf(
                    MissingAccount(id = 7L, name = "Salary", iban = "DE89370400440532013000", newlyMissing = true),
                ),
            ),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        // NO notice — the missing-accounts dialog's stash is the
        // presentation for this merge.
        assertNull(vm.zeroAccountNoticeBank)
        assertEquals(
            MissingAccountsSignal(
                accounts = listOf(MissingAccount(7L, "Salary", "DE89370400440532013000", newlyMissing = true)),
                bankName = null, // no re-auth flow in this test — degraded "at X" copy
            ),
            vm.missingAccountsSignal,
        )
    }

    @Test
    fun zeroAccountNotice_continueRoutesToDashboard() = runTest(testDispatcher) {
        // "Continue to dashboard" (D11): consumes the notice, routes
        // normally — completion unchanged.
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        vm.continueToDashboardFromZeroAccountNotice()
        advanceUntilIdle()
        assertNull(vm.zeroAccountNoticeBank)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun zeroAccountNotice_connectAnotherBankReentersBankSelection() = runTest(testDispatcher) {
        // "Connect another bank" (D11): re-enters bank selection mid-flow
        // (onboarding mode — the notice only arms on the first connection).
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        vm.reconnectAnotherBankFromOnboarding()
        advanceUntilIdle()
        assertNull(vm.zeroAccountNoticeBank)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    // ---------------------------------------------------------------
    // Import-step confinement (task 11.11): the step composes inside the
    // dashboard's content zone — the bar stays live, the greeting renders
    // above the step, and the step's pending state persists across
    // tab-away/return. State-machine level: the dashboard surface stays
    // composed with the step active, tab switches are side-effect-free,
    // and no state auto-transitions.
    // ---------------------------------------------------------------

    @Test
    fun importStep_staysOnDashboardSurface_barStaysLive() = runTest(testDispatcher) {
        // The confinement ruling: the in-flight import keeps the user on
        // the DASHBOARD surface (the step composes in the content zone
        // beneath the standing chrome — the tab bar renders ALWAYS on
        // the dashboard surface). No routing change while the import
        // runs. Setup mirrors routeDashboard's contract: the resolver
        // routes to the dashboard FIRST, then arms the import.
        vm.openDashboardTab()
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = true),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        // Still in flight (syncInProgress=true) → still the dashboard
        // surface with the step composed, not a modal takeover.
        assertTrue(vm.importInProgress)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun importStep_failure_persistsRetryChoiceAcrossTabAway() = runTest(testDispatcher) {
        // The failure state persists its retry/continue choice (designer
        // confirm): a tab-away NEVER auto-transitions into the degraded
        // presentation — importFailed stays armed, the surface returns
        // to the step on tab-back. Setup mirrors routeDashboard's
        // contract: the dashboard surface is set, then the import arms.
        vm.openDashboardTab()
        fakeApi.nextImportBalancesResult = null // import trigger fails → importFailed arms
        vm.startInitialImport()
        advanceUntilIdle()
        assertTrue(vm.importFailed)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        // Tab away to Settings and back: the failure choice persists —
        // no auto-continue, no signal clearing.
        vm.openSettingsTab()
        advanceUntilIdle()
        assertTrue(vm.importFailed)
        vm.openDashboardTab()
        advanceUntilIdle()
        assertTrue(vm.importFailed)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        // The user's explicit choice still routes normally.
        vm.continueToDashboard()
        advanceUntilIdle()
        assertFalse(vm.importFailed)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    @Test
    fun importStep_zeroAccountNotice_persistsAcrossTabAway_noAutoContinue() = runTest(testDispatcher) {
        // The zero-account notice persists as a composed pending decision
        // (designer confirm): tab-away does NOT dismiss it, and no silent
        // auto-continue runs — the notice is still pending on return.
        // Setup mirrors routeDashboard's contract.
        vm.openDashboardTab()
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank(accounts = emptyList())), syncInProgress = false),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertNotNull(vm.zeroAccountNoticeBank)
        vm.openSettingsTab()
        advanceUntilIdle()
        assertNotNull(vm.zeroAccountNoticeBank)
        vm.openDashboardTab()
        advanceUntilIdle()
        assertNotNull(vm.zeroAccountNoticeBank)
        assertEquals(Screen.Dashboard, vm.currentScreen)
        // Only the explicit action consumes the notice.
        vm.continueToDashboardFromZeroAccountNotice()
        advanceUntilIdle()
        assertNull(vm.zeroAccountNoticeBank)
    }

    @Test
    fun importCompletion_doesNotCancelActiveWizardFlow() = runTest(testDispatcher) {
        // The import step is a backgroundable process (app-navigation: the
        // user may edit settings or connect another bank mid-import; no
        // auto-continue). The completion poll used to route to the
        // dashboard unconditionally, cancelling whatever the user had
        // started meanwhile — e.g. a fresh add-bank wizard entered while
        // the PREVIOUS bank's import was still running. The completion
        // clears the import state and nothing else: the full-page wizard
        // overlay must survive.
        vm.openDashboardTab()
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = false),
        )
        vm.startInitialImport()
        // Mid-import, the user opens the add-bank wizard (full-page
        // overlay entered from the dashboard surface).
        vm.startAddBankFlow()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertTrue(vm.addModeActive)
        // The import's completion poll fires: state clears, the wizard
        // stays where the user is.
        advanceTimeBy(3100L)
        runCurrent()
        assertFalse(vm.importInProgress)
        assertFalse(vm.importFailed)
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertTrue(vm.addModeActive)
        assertEquals(OnboardingStep.BankSelection, vm.onboardingStep)
    }

    @Test
    fun importStep_greetingDataAvailable_aboveTheConfinedStep() = runTest(testDispatcher) {
        // Designer amendment 1 (state-machine level): the greeting
        // renders ABOVE the confined step — which requires the username
        // to be present while the step is composed. The resolver sets it
        // on every authenticated dashboard route; the step never gets a
        // blank canvas.
        fakeApi.nextAuthState = AuthState.Authenticated("admin")
        fakeApi.nextOnboardingState = dashboardRouteState()
        vm.checkAuth()
        advanceUntilIdle()
        assertEquals("admin", vm.username)
        // And the step arms on top of that authenticated state.
        fakeApi.nextImportBalancesResult = SyncTriggerResult(started = true, coalesced = false, cooldownRemainingSeconds = null)
        fakeApi.accountsDataSequence = listOf(
            AccountsData(banks = listOf(connectedBank()), syncInProgress = true),
        )
        vm.startInitialImport()
        advanceTimeBy(3100L)
        runCurrent()
        assertTrue(vm.importInProgress)
        assertEquals("admin", vm.username)
        assertEquals(Screen.Dashboard, vm.currentScreen)
    }

    // ---------------------------------------------------------------
    // Wizard origin (4.2/D2): the overlay exits to its origin surface
    // ---------------------------------------------------------------

    @Test
    fun addFlowFromSettings_exitsBackToSettings() = runTest(testDispatcher) {
        // The wizard is a full-page overlay (D2): entered from Settings,
        // the exit affordance returns there (not the dashboard).
        vm.openSettingsTab()
        advanceUntilIdle()
        vm.startAddBankFlow()
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(Screen.Settings, vm.wizardOriginScreen)
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.exitAddMode()
        advanceUntilIdle()
        assertEquals(Screen.Settings, vm.currentScreen)
    }

    @Test
    fun reAuthFromSettings_exitsBackToSettings() = runTest(testDispatcher) {
        // Same origin rule for the re-authorization flow (D2/D6).
        vm.openSettingsTab()
        advanceUntilIdle()
        fakeApi.nextStartAuthResult = StartAuthResult.Ok("https://bank.example/auth")
        vm.startReauthorizationFlow(connectedBank())
        advanceUntilIdle()
        assertEquals(Screen.Onboarding, vm.currentScreen)
        assertEquals(Screen.Settings, vm.wizardOriginScreen)
        fakeApi.accountsDataSequence = listOf(AccountsData(banks = emptyList(), syncInProgress = false))
        vm.exitReAuthMode()
        advanceUntilIdle()
        assertEquals(Screen.Settings, vm.currentScreen)
    }

    // ---------------------------------------------------------------
    // Transaction stream loading (review B4/B5)
    // ---------------------------------------------------------------

    /** An accounts-payload account: `inConsent == 0` is a LOCAL COPY. */
    private fun filteredAccount(id: Long, inConsent: Long = 1L): AccountData = AccountData(
        id = id,
        name = "Account $id",
        iban = null,
        currency = "EUR",
        balanceAmount = null,
        balanceCurrency = null,
        balanceType = null,
        referenceDate = null,
        fetchedAt = null,
        inConsent = inConsent,
    )

    @Test
    fun relaunchDuringSlowLoad_keepsTheNewJobsLoadingFlag() = runTest(testDispatcher) {
        // B4: every search keystroke cancels the in-flight load and starts a
        // replacement. The cancelled job's finally used to run AFTER the
        // replacement's inline prefix (cancellation resumption is queued, the
        // launch prefix is not) and cleared the replacement's flags — the
        // loading placeholder flickered away mid-load on a slow network.
        fakeApi.transactionsCallDelayMs = 1_000L
        fakeApi.nextTransactionsResponse = TransactionsResponse(emptyList(), null, 0L)
        fakeApi.nextUpcomingTransactionsResponse = TransactionsResponse(emptyList(), null, 0L)

        vm.loadTransactions()
        runCurrent() // the first load's two zone calls suspend in the delay
        assertTrue(vm.isTransactionsLoading, "the first load is in flight")
        assertEquals(2, fakeApi.transactionsCalls.size)

        advanceTimeBy(400L)
        runCurrent()
        assertTrue(vm.isTransactionsLoading, "still the first load")

        // A search keystroke relaunches mid-flight: the first job is cancelled,
        // the replacement's prefix claims the flags.
        vm.loadTransactions()
        runCurrent()

        assertTrue(
            vm.isTransactionsLoading,
            "the cancelled job's finally must not clear the replacement's loading flag",
        )
        assertFalse(vm.isPagingTransactions, "the replacement is a full reload, not a page")
        assertNull(vm.transactionsError, "cancellation is never recorded as a load error")

        // The flag holds until the REPLACEMENT completes (t = 400 + 1000).
        advanceTimeBy(500L)
        runCurrent()
        assertTrue(vm.isTransactionsLoading, "the replacement is still in flight")

        advanceUntilIdle()
        assertFalse(vm.isTransactionsLoading, "cleared once the replacement lands")
        assertFalse(vm.isPagingTransactions)
        assertNull(vm.transactionsError)
    }

    @Test
    fun failedInitialLoad_isRecorded_notRenderedAsAnEmptyAccount() = runTest(testDispatcher) {
        // ApiClient folds transport/HTTP failures into null. With no stale rows
        // to keep, an unrecorded failure is indistinguishable from an empty
        // account ("No transactions found" for both).
        vm.loadTransactions()
        advanceUntilIdle()
        assertFalse(vm.isTransactionsLoading)
        assertTrue(vm.transactionsStream.isEmpty())
        assertNotNull(vm.transactionsError, "a failed load is distinguishable from an empty account")

        // A successful reload clears the stale failure.
        fakeApi.nextTransactionsResponse = TransactionsResponse(emptyList(), null, 0L)
        vm.loadTransactions()
        advanceUntilIdle()
        assertNull(vm.transactionsError, "a fresh load clears the previous failure")
    }

    @Test
    fun nullSelection_withOnlyLocalCopyAccounts_signalsTheExplicitEmptySelection() = runTest(testDispatcher) {
        // B5: null stored selection + zero live accounts (every account
        // in_consent = 0 after a re-authorization dropped the live copies).
        // The absent parameter would mean "EVERY account" server-side —
        // local copies included — while the picker is fully unchecked (the
        // 9.13 "No accounts selected" story): the pill/picker/list
        // contradiction 9.13/9.15 ban.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(
                    connectedBank(accounts = listOf(filteredAccount(7L, inConsent = 0L))),
                ),
                syncInProgress = false,
            ),
        )
        vm.refreshAccounts()
        advanceUntilIdle()
        assertNull(vm.transactionsSelectedAccountIds, "the stored selection stays the derived default")

        vm.loadTransactions()
        advanceUntilIdle()

        val mainCall = fakeApi.transactionsCalls.single { it.zone == null }
        assertEquals(
            emptyList<Long>(),
            mainCall.accountIds,
            "9.13: the request signals an EXPLICIT EMPTY selection (account_id=), never the absent parameter",
        )
        val upcomingCall = fakeApi.transactionsCalls.single { it.zone == "upcoming" }
        assertEquals(emptyList<Long>(), upcomingCall.accountIds)
    }

    @Test
    fun nullSelection_withLiveAccounts_requestsOnlyTheLiveAccounts() = runTest(testDispatcher) {
        // The null-selection default is unchanged as long as one live account
        // exists: live-only-all-live, local copies excluded.
        fakeApi.accountsDataSequence = listOf(
            AccountsData(
                banks = listOf(
                    connectedBank(
                        accounts = listOf(
                            filteredAccount(1L),
                            filteredAccount(2L),
                            filteredAccount(3L, inConsent = 0L),
                        ),
                    ),
                ),
                syncInProgress = false,
            ),
        )
        vm.refreshAccounts()
        advanceUntilIdle()

        vm.loadTransactions()
        advanceUntilIdle()

        val mainCall = fakeApi.transactionsCalls.single { it.zone == null }
        assertEquals(listOf(1L, 2L), mainCall.accountIds, "the default selection stays live-only-all-live")
    }

    /** A dashboard-route state for resolver tests. */
    private fun dashboardRouteState(
        everOnboarded: Boolean? = null,
        firstConnectionImport: Boolean? = null,
    ): OnboardingState = OnboardingState(
        requiresRelogin = false,
        linkingCompleted = false,
        authCompleted = true,
        authError = null,
        selectedBank = null,
        authFailed = false,
        authErrorKind = null,
        authorizationId = null,
        route = "dashboard",
        appState = null,
        pendingAction = null,
        onboardingStage = null,
        stageBank = null,
        linkedBanks = emptyList(),
        pendingInitialImport = false,
        environment = null,
        everOnboarded = everOnboarded,
        firstConnectionImport = firstConnectionImport,
    )
}

/**
 * Fake [ApiClient] that records all calls and returns canned results.
 * Properties prefixed `next` are returned by the corresponding API method.
 * Lists prefixed with calls record every invocation.
 */
private class FakeApiClient(private val now: () -> Long = ::getCurrentEpochMillis) : ApiClient() {
    var nextAuthState: AuthState = AuthState.Unauthenticated
    var nextLoginResult: LoginResult = LoginResult.Failure("not configured")
    var nextOnboardingStatus: OnboardingStatus? = null
    var nextRedirectUrl: String? = null
    var nextStartResult: StartResult = StartResult.Error("not configured")
    var nextCompleteResult: CompleteResult = CompleteResult(false, null, "not configured")
    var completeCallDelayMs: Long = 0L

    /**
     * TTL provisioned by a successful [login] (client-side/watchdog D2): when
     * non-null the fake mirrors the real ApiClient — persist the TTL and reset
     * the activity clock to now. Null leaves storage untouched (the pre-change
     * fake semantics, so unrelated login tests are unaffected).
     */
    var nextLoginTtlMinutes: Long? = null

    /** Tri-state verdict returned by [probeSession]; default is "not a verdict". */
    var nextProbeResult: SessionProbeResult = SessionProbeResult.Unknown

    /** Number of [probeSession] invocations (task 4.1 assertions). */
    var probeCalls: Int = 0
        private set

    var nextOnboardingState: OnboardingState? = null
    var nextRegistrationInfo: RegistrationInfo? = null
    var nextAspspsResult: AspspsResult = AspspsResult.Ok(emptyList())
    var nextLinkAccountsResult: LinkAccountsResult = LinkAccountsResult.Error("not configured")
    var linkAccountsCallDelayMs: Long = 0L
    var nextStartAuthResult: StartAuthResult = StartAuthResult.Error("not configured")

    /**
     * Delay seam for the navigate-first regression tests (unify-auth-flow
     * 1.2/3.1): when > 0, [startAuth] suspends for this long, letting tests
     * observe the mid-request state (AuthProgress already selected, busy
     * raised, no redirect URL armed) before the response lands.
     */
    var startAuthCallDelayMs: Long = 0L
    var nextLinkStatus: Boolean? = null

    /**
     * Sequence of linking-session poll results (linking-state-automation
     * 4.7); a null entry simulates a transient poll-request failure. Once
     * exhausted, the last value repeats (a terminal state keeps the loop
     * stopped, so exhaustion only matters for waiting sequences).
     *
     * DEFAULT is a single [LinkingSessionPollState.Unavailable]: tests that
     * trigger the poll incidentally (linkAccounts success, linking_progress
     * restore, relinkAccount success) get a terminal first response, so the
     * loop stops and advanceUntilIdle() cannot hang on the infinite delay
     * loop. Tests for the poll itself configure the sequence explicitly.
     */
    var linkingSessionStatusSequence: List<LinkingSessionPollState?> =
        listOf(LinkingSessionPollState.Unavailable)
        set(value) {
            field = value
            linkingSessionStatusIndex = 0
        }
    var linkingSessionStatusCalls: Int = 0
        private set
    private var linkingSessionStatusIndex = 0

    // Delay hooks for busy-state regression tests: when > 0, the corresponding
    // API call suspends for this long, letting tests observe mid-request state
    // (e.g. isLoading held true while routing is still in flight).
    var onboardingStatusCallDelayMs: Long = 0L
    var startCallDelayMs: Long = 0L
    var aspspsCallDelayMs: Long = 0L
    var resetCallDelayMs: Long = 0L
    var cancelLinkingCallDelayMs: Long = 0L
    var resetCallCount = 0
    var cancelLinkingCallCount = 0
    var aspspsCallCount = 0
        private set

    override suspend fun getOnboardingState(): OnboardingState? {
        // Sequential route responses for the registration-in-flight re-route
        // poll (9.5): when the sequence is empty, `nextOnboardingState` is
        // returned as before (single-response semantics for every other test).
        if (onboardingStateSequence.isEmpty()) return nextOnboardingState
        onboardingStateCallCount++
        val index = onboardingStateCallCount - 1
        return if (index < onboardingStateSequence.size) onboardingStateSequence[index] else nextOnboardingState
    }

    /**
     * Sequence of state responses; re-assigning resets the call count (same
     * convention as [waitStatusSequence]). Once exhausted, falls back to
     * [nextOnboardingState].
     */
    var onboardingStateSequence: List<OnboardingState> = emptyList()
        set(value) {
            field = value
            onboardingStateCallCount = 0
        }
    var onboardingStateCallCount: Int = 0
        private set
    override suspend fun getAspsps(): AspspsResult {
        if (aspspsCallDelayMs > 0) delay(aspspsCallDelayMs)
        aspspsCallCount++
        return nextAspspsResult
    }
    override suspend fun resetOnboardingCredentials(): Boolean {
        if (resetCallDelayMs > 0) delay(resetCallDelayMs)
        resetCallCount++
        return true
    }
    override suspend fun cancelLinking(): Boolean {
        if (cancelLinkingCallDelayMs > 0) delay(cancelLinkingCallDelayMs)
        cancelLinkingCallCount++
        return true
    }
    override suspend fun linkAccounts(country: String, psuType: String, aspspName: String): LinkAccountsResult {
        if (linkAccountsCallDelayMs > 0) delay(linkAccountsCallDelayMs)
        linkAccountsCallCount++
        return nextLinkAccountsResult
    }

    var linkAccountsCallCount = 0
    override suspend fun startAuth(aspspName: String, aspspCountry: String, psuType: String): StartAuthResult {
        if (startAuthCallDelayMs > 0) delay(startAuthCallDelayMs)
        startAuthCalls.add(StartAuthCall(aspspName, aspspCountry, psuType))
        return nextStartAuthResult
    }

    // --- Manual refresh (POST /api/sync) fakes ---
    var nextSyncTriggerResult: SyncTriggerResult? = null
        set(value) {
            field = value
            triggerSyncCallCount = 0
        }
    var triggerSyncCallCount = 0
        private set
    override suspend fun triggerSync(): SyncTriggerResult? {
        triggerSyncCallCount++
        return nextSyncTriggerResult
    }

    /** Sequential /api/accounts responses for the sync-in-flight poll. */
    var accountsDataSequence: List<AccountsData?> = emptyList()
        set(value) {
            field = value
            accountsDataCallCount = 0
        }
    var accountsDataCallCount = 0
        private set
    override suspend fun getAccounts(): AccountsData? {
        accountsDataCallCount++
        val index = accountsDataCallCount - 1
        return if (index < accountsDataSequence.size) accountsDataSequence[index] else null
    }

    // --- Bank-connection-management fakes (remove / delete-local / import) ---

    var nextImportBalancesResult: SyncTriggerResult? = null
        set(value) {
            field = value
            importBalancesCallCount = 0
        }
    var importBalancesCallCount = 0
        private set
    /** Captures the retry-parts scoping of the last import call (empty = full import). */
    var lastImportRetryParts: Set<String> = emptySet()
        private set
    override suspend fun importBalances(retryParts: Set<String>): SyncTriggerResult? {
        importBalancesCallCount++
        lastImportRetryParts = retryParts
        return nextImportBalancesResult
    }

    var nextRemoveConnectionResult: RemoveConnectionResult? = null
        set(value) {
            field = value
            removeConnectionCalls.clear()
        }
    var removeConnectionCalls: MutableList<Pair<String, String>> = mutableListOf()
    override suspend fun removeConnection(aspspName: String, aspspCountry: String): RemoveConnectionResult {
        removeConnectionCalls.add(aspspName to aspspCountry)
        return nextRemoveConnectionResult ?: RemoveConnectionResult.Error("not configured")
    }

    var nextDeleteLocalAccountsResult: List<Long>? = null
        set(value) {
            field = value
            deleteLocalAccountsCalls.clear()
        }

    /**
     * Sequential delete-local results for retry paths (same convention as
     * [accountsDataSequence]): when NON-EMPTY, each call consumes the next
     * entry — a null entry simulates a request failure — and the last entry
     * repeats once exhausted; when EMPTY, [nextDeleteLocalAccountsResult]
     * applies (single-response semantics, the pre-existing convention).
     * Re-assigning resets the index AND clears [deleteLocalAccountsCalls]
     * (same reset semantics as [nextDeleteLocalAccountsResult] — its
     * clear-on-set is why a retry test cannot simply re-assign the
     * single-response var between calls and still read both entries from
     * the recorder).
     */
    var deleteLocalAccountsResultSequence: List<List<Long>?> = emptyList()
        set(value) {
            field = value
            deleteLocalAccountsResultIndex = 0
            deleteLocalAccountsCalls.clear()
        }
    private var deleteLocalAccountsResultIndex = 0
    var deleteLocalAccountsCalls: MutableList<List<Long>> = mutableListOf()
    override suspend fun deleteLocalAccounts(accountIds: List<Long>): List<Long>? {
        deleteLocalAccountsCalls.add(accountIds)
        if (deleteLocalAccountsResultSequence.isEmpty()) return nextDeleteLocalAccountsResult
        val index = deleteLocalAccountsResultIndex
        deleteLocalAccountsResultIndex++
        return if (index < deleteLocalAccountsResultSequence.size) {
            deleteLocalAccountsResultSequence[index]
        } else {
            deleteLocalAccountsResultSequence.last()
        }
    }

    var nextTransactionsResponse: TransactionsResponse? = null
    var nextUpcomingTransactionsResponse: TransactionsResponse? = null

    /**
     * When > 0, [getTransactions] suspends for this long (the busy-state
     * seam precedent of [aspspsCallDelayMs]): the B4 cancellation-race test
     * needs a load that is observably in flight across a relaunch.
     */
    var transactionsCallDelayMs: Long = 0L
    var transactionsCalls: MutableList<TransactionsCallRecord> = mutableListOf()

    override suspend fun getTransactions(
        accountIds: List<Long>?,
        dateFrom: String?,
        dateTo: String?,
        status: String?,
        search: String?,
        cursor: String?,
        zone: String?,
    ): TransactionsResponse? {
        transactionsCalls.add(
            TransactionsCallRecord(
                accountIds = accountIds,
                dateFrom = dateFrom,
                dateTo = dateTo,
                status = status,
                search = search,
                cursor = cursor,
                zone = zone,
            )
        )
        if (transactionsCallDelayMs > 0) delay(transactionsCallDelayMs)
        return if (zone == "upcoming") {
            nextUpcomingTransactionsResponse
        } else {
            nextTransactionsResponse
        }
    }

    override suspend fun getLinkStatus(aspspName: String?, aspspCountry: String?): Boolean? {
        linkStatusCalls.add(aspspName to aspspCountry)
        return nextLinkStatus
    }
    override suspend fun getLinkingSessionStatus(): LinkingSessionPollState? {
        linkingSessionStatusCalls++
        if (linkingSessionStatusSequence.isEmpty()) return LinkingSessionPollState.Unavailable
        val index = linkingSessionStatusIndex
        return if (index < linkingSessionStatusSequence.size) {
            linkingSessionStatusIndex++
            linkingSessionStatusSequence[index]
        } else {
            linkingSessionStatusSequence.last()
        }
    }

    /** Sequence of poll results; if `waitStatusRepeat` is true, the last value repeats. */
    var waitStatusSequence: List<WaitStatus> = emptyList()
        // Re-assigning the sequence starts a fresh poll run: without this reset,
        // a second startOnboarding attempt in the same test would read past the
        // end of the new sequence and poll Pending forever (infinite loop).
        set(value) {
            field = value
            pollIndex = 0
        }
    var waitStatusRepeat: Boolean = false
    private var pollIndex: Int = 0

    var loginCalls: MutableList<Pair<String, String>>? = null
    var startCalls: MutableList<String> = mutableListOf()
    var pollCalls: MutableList<String> = mutableListOf()
    var completeCalls: MutableList<CompleteCall>? = mutableListOf()
    var linkStatusCalls: MutableList<Pair<String?, String?>> = mutableListOf()
    var startAuthCalls: MutableList<StartAuthCall> = mutableListOf()

    data class CompleteCall(
        val state: String,
        val environment: String,
        val redirectUrl: String,
        val overrides: ProductionFieldOverrides?,
    )

    data class StartAuthCall(
        val aspspName: String,
        val aspspCountry: String,
        val psuType: String,
    )

    data class TransactionsCallRecord(
        val accountIds: List<Long>?,
        val dateFrom: String?,
        val dateTo: String?,
        val status: String?,
        val search: String?,
        val cursor: String?,
        val zone: String?,
    )

    override suspend fun login(username: String, password: String): LoginResult {
        if (loginCalls == null) loginCalls = mutableListOf()
        loginCalls!!.add(username to password)
        val result = nextLoginResult
        if (result is LoginResult.Success) {
            // Mirror the real ApiClient: a 200 resets the activity clock, and
            // (when configured) persists the provisioned TTL.
            nextLoginTtlMinutes?.let {
                localStorageSet(AppViewModel.TTL_KEY, it.toString())
            }
            localStorageSet(AppViewModel.LAST_ACTIVITY_KEY, now().toString())
        }
        return result
    }

    override suspend fun logout(): Boolean = true

    override suspend fun checkAuth(): AuthState = nextAuthState

    override suspend fun probeSession(): SessionProbeResult {
        probeCalls++
        return nextProbeResult
    }

    override suspend fun getOnboardingStatus(): OnboardingStatus? {
        if (onboardingStatusCallDelayMs > 0) delay(onboardingStatusCallDelayMs)
        return nextOnboardingStatus
    }

    override suspend fun getOnboardingRedirectUrl(): String? = nextRedirectUrl

    override suspend fun getRegistrationInfo(): RegistrationInfo? = nextRegistrationInfo

    override suspend fun startOnboarding(email: String): StartResult {
        if (startCallDelayMs > 0) delay(startCallDelayMs)
        startCalls.add(email)
        return nextStartResult
    }

    override suspend fun pollOnboardingWait(state: String): WaitStatus? {
        pollCalls.add(state)
        if (waitStatusSequence.isEmpty()) return WaitStatus.Pending
        val result = if (pollIndex < waitStatusSequence.size) {
            waitStatusSequence[pollIndex].also { pollIndex++ }
        } else {
            // Past end of sequence: repeat last, or return Pending if empty
            if (waitStatusRepeat) waitStatusSequence.last() else WaitStatus.Pending
        }
        return result
    }

    override suspend fun completeOnboarding(
        state: String,
        environment: String,
        redirectUrl: String,
        productionOverrides: ProductionFieldOverrides?,
    ): CompleteResult {
        if (completeCallDelayMs > 0) delay(completeCallDelayMs)
        completeCalls?.add(CompleteCall(state, environment, redirectUrl, productionOverrides))
        return nextCompleteResult
    }
}
