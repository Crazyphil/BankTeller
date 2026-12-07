package it.kapfer.bankteller.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.kapfer.bankteller.ApiClient
import it.kapfer.bankteller.AppViewModel
import it.kapfer.bankteller.Aspssp
import it.kapfer.bankteller.AspspsState
import it.kapfer.bankteller.LinkingSessionPollState
import it.kapfer.bankteller.OnboardingStep
import it.kapfer.bankteller.ProductionFieldOverrides
import it.kapfer.bankteller.authFailureCopy
import it.kapfer.bankteller.closeSandboxCredentialsPopupIfOpen
import it.kapfer.bankteller.createHttpClient

import it.kapfer.bankteller.openUrlInNewTab
import it.kapfer.bankteller.openSandboxCredentialsPopup
import it.kapfer.bankteller.redirectTo
import it.kapfer.bankteller.jetBrainsMonoFamily
import it.kapfer.bankteller.ui.components.ActionButton
import it.kapfer.bankteller.ui.components.BankAvatar
import it.kapfer.bankteller.ui.components.BankLogo
import it.kapfer.bankteller.ui.components.QuietActionButton
import it.kapfer.bankteller.ui.components.WaitingIndicator
import it.kapfer.bankteller.ui.components.BrandedTopBar
import it.kapfer.bankteller.ui.components.CropSignaledScroll
import it.kapfer.bankteller.ui.components.DecisionBox
import it.kapfer.bankteller.ui.components.LedgerScrollbar
import it.kapfer.bankteller.ui.components.QuietButton
import it.kapfer.bankteller.ui.components.ScreenShell
import it.kapfer.bankteller.ui.components.ThemeToggle
import it.kapfer.bankteller.ui.components.WizardScaffold
import it.kapfer.bankteller.ui.components.semantics.StatusText
import it.kapfer.bankteller.ui.components.semantics.collectionInfo
import it.kapfer.bankteller.ui.components.semantics.fieldName
import it.kapfer.bankteller.ui.theme.Dimens
import it.kapfer.bankteller.ui.theme.LocalBankTellerColors
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.encodeURLParameter
import org.jetbrains.skia.Image as SkiaImage
import androidx.compose.ui.graphics.toComposeImageBitmap

// Same-package panel + URL builder (task 8.5/8.7).

/**
 * Root composable for the Enable Banking onboarding flow.
 *
 * Dispatches to the appropriate step composable based on [viewModel.onboardingStep].
 * Tasks 7.3 – 7.7. App chrome (task 11.5): a [BrandedTopBar] with the theme toggle
 * as the FIRST actions item, then logout — replacing ad-hoc logout buttons buried
 * in individual wizard steps.
 */
@Composable
fun OnboardingScreen(viewModel: AppViewModel) {
    ScreenShell(
        maxWidth = Dimens.contentMaxWidth,
        // des-3 / §6.1.5: the wizard manages its own scroll — the
        // WizardScaffold fills the shell's content zone as the layout
        // authority; a scrolling shell would double-wrap it.
        scrollable = false,
        topBar = {
            BrandedTopBar(
                actions = {
                    ThemeToggle()
                    TextButton(
                        onClick = { viewModel.logout() },
                    ) {
                        Text("Logout")
                    }
                },
            )
        },
    ) {
        // Non-blocking status note (deleted-app-detection 3.3): informational
        // banner for inactive-but-linked apps or non-null pending actions.
        // Advisory only — the wizard itself is unchanged; the note can be
        // dismissed and never gates routing or resets credentials.
        viewModel.onboardingStatusNote?.let { note ->
            StatusNote(
                text = note,
                onDismiss = { viewModel.dismissOnboardingStatusNote() },
            )
            Spacer(modifier = Modifier.height(Dimens.sm))
        }

        // Mode-aware step resolution (task 7.4 — structural mode separation):
        // in add-mode an onboarding-only step (email entry, waiting for
        // authentication, registration review, verifying, activation guide)
        // can never render — [viewModel.resolvedWizardStep] coerces it to
        // BankSelection, and the guard below abandons to the dashboard rather
        // than ever composing an onboarding-only step.
        val step = viewModel.resolvedWizardStep
        LaunchedEffect(step) {
            // Coercion backstop: if add-mode state ever resolved a coerced
            // step (onboardingStep outside the connect set while add-mode is
            // active), leave the wizard entirely — no onboarding-only step
            // renders in add-mode, ever.
            if (viewModel.addModeActive && step != viewModel.onboardingStep) {
                viewModel.exitAddMode()
            }
        }

        // The step fills the remaining content-zone height (des-3): the
        // wizard scaffold is the layout authority below the (optional)
        // status note.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (step) {
                OnboardingStep.EmailEntry -> EmailEntryStep(viewModel)
                OnboardingStep.WaitingForAuthentication -> WaitingStep(viewModel)
                OnboardingStep.RegistrationReview -> RegistrationReviewStep(viewModel)
                OnboardingStep.Verifying -> VerifyingStep(viewModel)
                OnboardingStep.ActivationGuide -> ActivationGuideStep(viewModel)
                OnboardingStep.BankSelection -> BankSelectionStep(viewModel)
                OnboardingStep.LinkingProgress -> LinkingProgressStep(viewModel)
                OnboardingStep.AuthProgress -> AuthProgressStep(viewModel)
            }
        }
    }
}

// ---------------------------------------------------------------
// StatusNote (deleted-app-detection 3.3)
// ---------------------------------------------------------------

/**
 * Non-blocking informational note about the Enable Banking application status
 * (inactive-but-linked or a pending action). Dismissible, purely advisory:
 * it never gates routing, never forces re-onboarding, and never resets
 * credentials. Styled as a brass attention banner consistent with the
 * wizard's existing DecisionBox treatment.
 */
@Composable
private fun StatusNote(
    text: String,
    onDismiss: () -> Unit,
) {
    DecisionBox(
        tint = LocalBankTellerColors.current.brass,
        borderColor = LocalBankTellerColors.current.brassText,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                // Two-state brass on the wash mount: the glyph reads
                // brassText (bronze) — the gold glyph on its own wash
                // over sc measured 2.9969:1, under the 3:1 non-text
                // threshold (the D2 sideline precedent, applied to the
                // glyph carrier).
                tint = LocalBankTellerColors.current.brassText,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss")
            }
        }
    }
}

// ---------------------------------------------------------------
// EmailEntryStep (task 7.4)
// ---------------------------------------------------------------

/**
 * First onboarding step: collect the user's Enable Banking email.
 * Fetches the server-derived redirect URL for informational display.
 */
@Composable
private fun EmailEntryStep(viewModel: AppViewModel) {
    // Fetch the derived redirect URL on first composition
    LaunchedEffect(Unit) {
        viewModel.loadDerivedRedirectUrl()
    }

    val emailFocusRequester = remember { FocusRequester() }
    // Auto-focus the email field so the user can start typing immediately
    LaunchedEffect(Unit) {
        emailFocusRequester.requestFocus()
    }

    var email by remember { mutableStateOf("") }
    var emailError by remember { mutableStateOf<String?>(null) }

    val submit = {
        if (email.isBlank() || !email.contains("@")) {
            emailError = "Please enter a valid email address"
        } else {
            viewModel.startOnboarding(email.trim())
        }
    }

    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Enable Banking setup",
        oneLiner = "Enter your Enable Banking email to begin. BankTeller will send a login link to that address.",
        progress = viewModel.wizardFlowContext().progress(),
        onBack = null,
        forward = {
            ActionButton(onClick = submit, label = "Send login email")
        },
    ) {
        OutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                emailError = null
            },
            label = { Text("Email") },
            singleLine = true,
            isError = emailError != null,
            supportingText = emailError?.let { err -> { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier
                .fillMaxWidth()
                .fieldName("Email")
                .focusRequester(emailFocusRequester),
        )

        // Display the derived redirect URL as informational text
        val derivedUrl = viewModel.onboardingDerivedRedirectUrl
        if (derivedUrl != null) {
            Text(
                text = buildAnnotatedString {
                    append("BankTeller will use ")
                    withStyle(SpanStyle(fontFamily = jetBrainsMonoFamily())) {
                        append(derivedUrl)
                    }
                    append(" for the email-link redirect — fix your reverse proxy config if this looks wrong.")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "Loading redirect URL…",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Show error from server
        viewModel.onboardingError?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------------------------------------------------------------
// WaitingStep (task 7.5)
// ---------------------------------------------------------------

/**
 * Waiting-for-authentication step: tells the user to check their email
 * and shows a loading indicator while polling for completion.
 */
@Composable
private fun WaitingStep(viewModel: AppViewModel) {
    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Check your email",
        oneLiner = "We sent a login email to ${viewModel.onboardingEmail}. Click the link in that email to continue. You can click the link on another device — this tab will auto-advance.",
        progress = viewModel.wizardFlowContext().progress(),
        onBack = { viewModel.resetOnboarding() },
        backLabel = "Start over",
        backServerAction = true, // POST reset credentials — disable while in flight
        forward = null,
    ) {
        WaitingIndicator.Zone()

        val derivedUrl = viewModel.onboardingDerivedRedirectUrl
        if (derivedUrl != null) {
            Text(
                text = buildAnnotatedString {
                    append("Redirect URL in use: ")
                    withStyle(SpanStyle(fontFamily = jetBrainsMonoFamily())) {
                        append(derivedUrl)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "If the email doesn't arrive: check the address for typos and your spam " +
                        "folder. Delivery through Google Identity Toolkit can take a minute or two.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "If the email arrives but clicking the link shows a browser error: check " +
                        "that the redirect URL above is reachable from your browser (a " +
                        "misconfigured reverse proxy is the usual cause).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------
// RegistrationReviewStep (task 7.5a, D13)
// ---------------------------------------------------------------

/**
 * Registration review step: environment selection, redirect URL (editable),
 * and production field overrides.
 */
@Composable
private fun RegistrationReviewStep(viewModel: AppViewModel) {
    // Refresh the derived redirect URL on first composition
    LaunchedEffect(Unit) {
        viewModel.loadDerivedRedirectUrl()
    }

    val derivedUrl = viewModel.onboardingDerivedRedirectUrl
    val host = remember(derivedUrl) {
        if (derivedUrl != null) deriveHost(derivedUrl) else ""
    }

    // Registration info arrives asynchronously (gate-routed users). Auto-fill the
    // redirect URL / GDPR email while the user has not edited them; once the user
    // types, their input wins and is never clobbered by a late-arriving value.
    val infoRedirectUrl = viewModel.registrationInfoRedirectUrl
    val infoEmail = viewModel.registrationInfoEmail

    var environment by remember { mutableStateOf("PRODUCTION") }
    var hasEditedRedirectUrl by remember { mutableStateOf(false) }
    var hasEditedGdprEmail by remember { mutableStateOf(false) }
    var redirectUrl by remember {
        mutableStateOf(infoRedirectUrl ?: derivedUrl ?: "")
    }
    var urlError by remember { mutableStateOf<String?>(null) }
    var description by remember { mutableStateOf("BankTeller") }
    var gdprEmail by remember {
        mutableStateOf(infoEmail ?: viewModel.onboardingEmail)
    }
    var privacyUrl by remember(host) { mutableStateOf(if (host.isNotEmpty()) "$host/privacy" else "") }
    var termsUrl by remember(host) { mutableStateOf(if (host.isNotEmpty()) "$host/terms" else "") }

    // Apply late-arriving registration info (async fetch) unless the user edited.
    LaunchedEffect(infoRedirectUrl, derivedUrl) {
        if (!hasEditedRedirectUrl && !infoRedirectUrl.isNullOrEmpty()) {
            redirectUrl = infoRedirectUrl
        } else if (!hasEditedRedirectUrl && redirectUrl.isEmpty() && !derivedUrl.isNullOrEmpty()) {
            redirectUrl = derivedUrl
        }
    }
    LaunchedEffect(infoEmail) {
        if (!hasEditedGdprEmail && !infoEmail.isNullOrEmpty()) {
            gdprEmail = infoEmail
        }
    }

    val submit = {
        if (!redirectUrl.startsWith("http://") && !redirectUrl.startsWith("https://")) {
            urlError = "Redirect URL must start with http:// or https://"
        } else {
            urlError = null
            val overrides = if (environment == "PRODUCTION") {
                ProductionFieldOverrides(description, gdprEmail, privacyUrl, termsUrl)
            } else {
                null
            }
            viewModel.submitRegistration(environment, redirectUrl, overrides)
        }
    }

    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Review registration",
        oneLiner = "Review the registration details before submitting.",
        progress = viewModel.wizardFlowContext().progress(),
        onBack = { viewModel.resetOnboarding() },
        backLabel = "Back to email",
        backServerAction = true, // POST reset credentials — disable while in flight
        forward = {
            ActionButton(onClick = submit, label = "Register")
        },
    ) {
        // Show retryable error banner so the user knows what to fix
        viewModel.onboardingError?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        // --- Environment radio group ---
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            Text(
                text = "Environment",
                style = MaterialTheme.typography.titleSmall,
            )

            EnvironmentOption(
                label = "PRODUCTION",
                description = "For accessing your real bank accounts. After registration, you will " +
                        "need to complete one manual step on the Enable Banking control panel: link " +
                        "at least one of your accounts to activate the app for production use. " +
                        "Production apps cannot be transferred to sandbox — you would need to re-run " +
                        "onboarding to switch environments.",
                selected = environment == "PRODUCTION",
                onClick = { environment = "PRODUCTION" },
            )

            EnvironmentOption(
                label = "SANDBOX",
                description = "For testing against simulated banks with test data. Auto-activated, " +
                        "no manual step required. Sandbox apps cannot be transferred to production — " +
                        "you would need to re-run onboarding with the PRODUCTION environment to " +
                        "access real accounts.",
                selected = environment == "SANDBOX",
                onClick = { environment = "SANDBOX" },
            )
        }

        // --- Redirect URL ---
        OutlinedTextField(
            value = redirectUrl,
            onValueChange = {
                redirectUrl = it
                hasEditedRedirectUrl = true
                urlError = null
                viewModel.clearOnboardingError()
            },
            label = { Text("Redirect URL") },
            singleLine = true,
            isError = urlError != null,
            supportingText = urlError?.let { err -> { Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth().fieldName("Redirect URL"),
        )

        // --- Production field overrides (only shown for PRODUCTION) ---
        if (environment == "PRODUCTION") {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
                Text(
                    text = "Production field overrides",
                    style = MaterialTheme.typography.titleSmall,
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = {
                        description = it
                        viewModel.clearOnboardingError()
                    },
                    label = { Text("Description") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().fieldName("Description"),
                )

                OutlinedTextField(
                    value = gdprEmail,
                    onValueChange = {
                        gdprEmail = it
                        hasEditedGdprEmail = true
                        viewModel.clearOnboardingError()
                    },
                    label = { Text("GDPR email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().fieldName("GDPR email"),
                )

                OutlinedTextField(
                    value = privacyUrl,
                    onValueChange = {
                        privacyUrl = it
                        viewModel.clearOnboardingError()
                    },
                    label = { Text("Privacy URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().fieldName("Privacy URL"),
                )

                OutlinedTextField(
                    value = termsUrl,
                    onValueChange = {
                        termsUrl = it
                        viewModel.clearOnboardingError()
                    },
                    label = { Text("Terms URL") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier.fillMaxWidth().fieldName("Terms URL"),
                )
            }
        }
    }
}

// ---------------------------------------------------------------
// VerifyingStep (task 7.6)
// ---------------------------------------------------------------

/**
 * Pending state while the completion call is in-flight.
 * Shows an error + restart action if [viewModel.onboardingError] is non-null.
 */
@Composable
private fun VerifyingStep(viewModel: AppViewModel) {
    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Verifying…",
        oneLiner = null,
        progress = viewModel.wizardFlowContext().progress(),
        onBack = null,
        forward = null,
    ) {
        if (viewModel.onboardingError == null) {
            WaitingIndicator.Zone()
        }

        viewModel.onboardingError?.let { error ->
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )

            Button(onClick = { viewModel.cancelOnboarding() }) {
                Text("Restart onboarding")
            }
        }
    }
}

// ---------------------------------------------------------------
// ActivationGuideStep (task 7.1, 7.7)
// ---------------------------------------------------------------

/**
 * Explains the two-step bank setup process (account linking in a new tab + session auth in current tab).
 * Provides a primary button to start bank setup and a restart option.
 * Logout lives in the BrandedTopBar (task 11.5) — the back slot is not repurposed.
 */
@Composable
private fun ActivationGuideStep(viewModel: AppViewModel) {
    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Complete bank setup",
        oneLiner = "Bank setup requires a two-step authorization process with your bank.",
        progress = viewModel.wizardFlowContext().progress(),
        onBack = null,
        extraActions = {
            QuietActionButton(
                onClick = { viewModel.resetOnboarding() },
                label = "Restart onboarding",
            )
        },
        forward = {
            ActionButton(onClick = { viewModel.startBankSetup() }, label = "Start Bank Setup")
        },
    ) {
        // Two-step explanation as Tier 2 groups
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.sm)) {
            Text(
                text = "1. Account linking",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Connects Enable Banking to your financial institution in a new browser tab.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "2. Session authorization",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = "Grants active session permissions in this tab.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = "Both steps are required to provide free access to your accounts.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------
// Country Name Mapping & Avatar Helpers
// ---------------------------------------------------------------

private val countryCodeToNameMap = mapOf(
    "AT" to "Austria",
    "BE" to "Belgium",
    "BG" to "Bulgaria",
    "CY" to "Cyprus",
    "CZ" to "Czechia",
    "DE" to "Germany",
    "DK" to "Denmark",
    "EE" to "Estonia",
    "ES" to "Spain",
    "FI" to "Finland",
    "FR" to "France",
    "GR" to "Greece",
    "HR" to "Croatia",
    "HU" to "Hungary",
    "IE" to "Ireland",
    "IT" to "Italy",
    "LT" to "Lithuania",
    "LU" to "Luxembourg",
    "LV" to "Latvia",
    "MT" to "Malta",
    "NL" to "Netherlands",
    "PL" to "Poland",
    "PT" to "Portugal",
    "RO" to "Romania",
    "SE" to "Sweden",
    "SI" to "Slovenia",
    "SK" to "Slovakia",
    "NO" to "Norway",
    "IS" to "Iceland",
    "LI" to "Liechtenstein",
    "CH" to "Switzerland",
    "GB" to "United Kingdom",
)

/**
 * Fallback Provider Avatar rendering a 2-letter badge with a deterministic color.
 * Shared component (ui/components/BankAvatar.kt) — see DESIGN-LANGUAGE §6.2.
 */


/**
 * BankLogo: shared component (ui/components/BankLogo.kt) — loads the remote
 * logo PNG via ktor + Skia, falls back to BankAvatar (two-letter initials
 * avatar) on null logo, load failure, or while loading.
 */

// ---------------------------------------------------------------
// BankSelectionStep (task 8.1 - 8.5)
// ---------------------------------------------------------------

@Composable
private fun BankSelectionStep(viewModel: AppViewModel) {
    LaunchedEffect(Unit) {
        // D11: on the resume-card path the gate's background prefetch already
        // fetched (or is fetching) the catalog — the enter effect must not
        // fire a second request, and it must not raise the busy flag
        // (LocalActionBusy would disable the card's Continue button while
        // the prefetch is still in flight). The plain full-list path keeps
        // its fetch-on-enter behavior with its current busy semantics.
        if (viewModel.aspspsState is AspspsState.Loading && !viewModel.isResumeMode) {
            viewModel.loadAspsps()
        }
    }

    if (viewModel.isResumeMode) {
        // Enrichment state gates the card: while the /api/aspsps fetch is in
        // flight the card waits (logo/BIC may still arrive); if the fetch
        // failed, the card cannot be enriched, so surface the same error +
        // retry affordance as the bank list — the user can retry or pick
        // "Choose a different bank" below, which needs the list anyway.
        when (viewModel.aspspsState) {
            is AspspsState.Loading -> {
                WizardScaffold(
                    eyebrow = viewModel.wizardFlowContext().eyebrow,
                    title = "Choose your bank",
                    oneLiner = "Confirm your account type to continue.",
                    progress = viewModel.wizardFlowContext().progress(),
                    onBack = null,
                    forward = {},
                ) {
                    WaitingIndicator.Zone()
                }
            }
            is AspspsState.Error -> {
                WizardScaffold(
                    eyebrow = viewModel.wizardFlowContext().eyebrow,
                    title = "Choose your bank",
                    oneLiner = "Confirm your account type to continue.",
                    progress = viewModel.wizardFlowContext().progress(),
                    onBack = null,
                    forward = {},
                ) {
                    Text(
                        text = (viewModel.aspspsState as AspspsState.Error).message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ActionButton(onClick = { viewModel.loadAspsps() }, label = "Retry")
                    Spacer(modifier = Modifier.height(Dimens.xs))
                    QuietButton(
                        onClick = { viewModel.dismissResumeCard() },
                        label = "Choose a different bank",
                    )
                }
            }
            else -> {
                val bankName = viewModel.selectedAspsp?.name ?: viewModel.selectedBankFromState?.aspspName ?: "Selected Bank"
        val bankCountry = viewModel.selectedAspsp?.country ?: viewModel.selectedBankFromState?.aspspCountry ?: ""
        val aspsp = viewModel.selectedAspsp
        val psuTypes = aspsp?.psuTypes?.ifEmpty { listOf("personal", "business") } ?: listOf("personal", "business")

        WizardScaffold(
            eyebrow = viewModel.wizardFlowContext().eyebrow,
            title = "Choose your bank",
            oneLiner = "Confirm your account type to continue.",
            progress = viewModel.wizardFlowContext().progress(),
            onBack = null,
            forward = {
                ActionButton(
                    onClick = { viewModel.continueResumeWithBank() },
                    label = "Continue with $bankName",
                    enabled = viewModel.selectedPsuType.isNotEmpty(),
                )
            },
        ) {
            OutlinedCard(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                colors = CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Dimens.lg),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (aspsp != null) {
                            BankLogo(bankName = aspsp.name, logoUrl = aspsp.logo, bic = aspsp.bic, contentDescription = "${aspsp.name} logo")
                        } else {
                            BankAvatar(bankName = bankName, bic = null)
                        }

                        Spacer(modifier = Modifier.width(Dimens.md))

                        Column(
                            modifier = Modifier.weight(1f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = bankName,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Spacer(modifier = Modifier.width(Dimens.sm))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                                ) {
                                    val status = aspsp?.status
                                    if (status == "yellow" || status == "red") {
                                        BankStatusBadge(status = status)
                                    }
                                    val countryName = countryCodeToNameMap[bankCountry.uppercase()]
                                    val displayCountry = if (countryName != null) {
                                        "${bankCountry.uppercase()} · $countryName"
                                    } else {
                                        bankCountry.uppercase()
                                    }
                                    Text(
                                        text = displayCountry,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (aspsp?.bic != null) {
                                Spacer(modifier = Modifier.height(Dimens.xs))
                                Text(
                                    text = "BIC: ${aspsp.bic}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = jetBrainsMonoFamily()),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.lg))

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                    Spacer(modifier = Modifier.height(Dimens.md))

                    Text(
                        text = "Account type",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    Spacer(modifier = Modifier.height(Dimens.sm))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
                    ) {
                        psuTypes.sortedBy { if (it == "personal") 0 else 1 }.forEach { psu ->
                            val psuSelected = viewModel.selectedPsuType == psu
                            FilterChip(
                                selected = psuSelected,
                                onClick = {
                                    viewModel.selectPsuType(psu)
                                },
                                label = {
                                    Text(
                                        text = psu.capitalizeFirstLetter(),
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                shape = MaterialTheme.shapes.small,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = psuSelected,
                                    borderColor = MaterialTheme.colorScheme.outline,
                                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                                    borderWidth = 1.dp,
                                    selectedBorderWidth = 1.dp,
                                ),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(Dimens.xs))

                    val isPsuConfirmed = viewModel.selectedPsuType.isNotEmpty()
                    val hasValidationErr = viewModel.linkError != null && !isPsuConfirmed
                    Text(
                        text = "Confirm your account type to continue",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (hasValidationErr) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    val selectedPsu = viewModel.selectedPsuType
                    val perTypeStatus = if (selectedPsu.isNotEmpty()) {
                        aspsp?.statusByPsuType?.get(selectedPsu.lowercase())
                    } else {
                        null
                    }
                    val psuStatus = perTypeStatus ?: aspsp?.status
                    if (psuStatus == "yellow" || psuStatus == "red") {
                        Spacer(modifier = Modifier.height(Dimens.sm))
                        CommitmentStatusWarning(
                            status = psuStatus,
                            psuType = if (perTypeStatus != null) selectedPsu.ifEmpty { null } else null,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(Dimens.xs))

            QuietButton(
                onClick = { viewModel.dismissResumeCard() },
                label = "Choose a different bank",
            )

            viewModel.linkError?.takeIf { viewModel.selectedPsuType.isNotEmpty() }?.let { err ->
                StatusText(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
            }
        }
    } else {
        var searchQuery by remember { mutableStateOf("") }
        // The bank list is this step's single scrollable (§6.1.5) — its
        // state drives the scaffold's dividers and the LedgerScrollbar.
        val bankListState = rememberLazyListState()

        WizardScaffold(
            eyebrow = viewModel.wizardFlowContext().eyebrow,
            title = "Choose your bank",
            oneLiner = "Search and select your bank.",
            progress = viewModel.wizardFlowContext().progress(),
            // Add-mode exit affordance (task 7.4): abandoning the wizard
            // returns to the dashboard, never to onboarding-abort/reroute.
            onBack = if (viewModel.isAddMode) {
                { viewModel.exitAddMode() }
            } else null,
            backLabel = if (viewModel.isAddMode) "Back to dashboard" else "Back",
            // Shape B (§6.1.5, D19): the LazyColumn below is the step's
            // primary scrollable — the scaffold's zone stays
            // non-scrolling; the list is wrapped in CropSignaledScroll
            // (below), which owns its crop-signal hairlines at the LIST'S
            // own bounds — never over the pinned search field.
            listScrollState = bankListState,
            forward = {
                val selected = viewModel.selectedAspsp
                if (selected != null) {
                    ActionButton(
                        onClick = { viewModel.linkAccounts() },
                        label = "Connect ${selected.name}",
                    )
                }
            },
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search by name, BIC, or country") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().fieldName("Search by name, BIC, or country"),
            )

            when (val state = viewModel.aspspsState) {
            is AspspsState.Loading -> {
                WaitingIndicator.Zone()
            }
                is AspspsState.Error -> {
                    Text(
                        text = state.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ActionButton(onClick = { viewModel.loadAspsps() }, label = "Retry")
                }
                is AspspsState.Loaded -> {
                    val query = searchQuery.trim().lowercase()
                    val filtered = remember(query, state.aspsps) {
                        if (query.isEmpty()) state.aspsps
                        else state.aspsps.filter { bank ->
                            val countryName = countryCodeToNameMap[bank.country.uppercase()]?.lowercase() ?: ""
                            bank.name.lowercase().contains(query) ||
                            bank.country.lowercase().contains(query) ||
                            countryName.contains(query) ||
                            (bank.bic?.lowercase()?.contains(query) == true)
                        }
                    }

                    if (filtered.isEmpty()) {
                        Text(
                            text = "No banks found matching your search.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        // Orientation line (task 8.5): in the SANDBOX
                        // environment the list is server-filtered to
                        // sandbox-connectable banks — a live count sets that
                        // expectation. While searching, the count reflects
                        // the matches. Structurally identical to the
                        // production list (no grouping) — only the count copy
                        // differs.
                        val isSandboxEnv = viewModel.registrationEnvironment == "SANDBOX"
                        Text(
                            text = when {
                                !isSandboxEnv -> "${filtered.size} banks"
                                query.isEmpty() -> "Showing ${filtered.size} banks available for sandbox testing."
                                else -> "Found ${filtered.size} matching sandbox banks."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        // CropSignaledScroll (task 11.14, D19): the
                        // crop-signal hairlines render at the LIST'S own
                        // bounds — top while scrolled past offset 0
                        // (BELOW the pinned search field and orientation
                        // line, never over them — the retired zone-edge
                        // overlay rendered over the search field because
                        // it assumed the whole zone was the scrollable),
                        // bottom while more banks remain below the fold.
                        // Composition order per D19: the wrapper's Box
                        // hosts the LazyColumn; the LedgerScrollbar wraps
                        // the same list state INSIDE the wrapper's
                        // content slot (the thumb's trailing-edge inset
                        // measures against the wrapper's bounds); the
                        // hairlines are the wrapper's own overlays.
                        // des-3: no height cap — the weighted wrapper
                        // takes the remaining content-zone height. The
                        // LazyColumn keeps its 12dp trailing padding so
                        // cards never slide under the thumb.
                        CropSignaledScroll(
                            listState = bankListState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        ) {
                            LedgerScrollbar(
                                listState = bankListState,
                                modifier = Modifier.matchParentSize(),
                            ) {
                                LazyColumn(
                                    state = bankListState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .collectionInfo(filtered.size)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(Dimens.sm),
                                ) {
                                items(
                                    items = filtered,
                                    key = { bank -> "${bank.name}-${bank.country}" },
                                ) { bank ->
                                    val isSelected = viewModel.selectedAspsp?.name == bank.name &&
                                            viewModel.selectedAspsp?.country == bank.country
                                    // bank-connection-management (onboarding
                                    // spec, SPA BankSelection step — this
                                    // change's modification of the archived
                                    // add-account-overview ruling): connected
                                    // banks are BLOCKED — one bank holds
                                    // exactly one authorization, so a
                                    // connected entry is disabled (no click,
                                    // dimmed identity) with a supporting
                                    // explanation. Its account set CAN be
                                    // extended in-product: by refreshing the
                                    // bank's authorization — the Settings
                                    // bank connections section's per-bank
                                    // "Refresh authorization" action (live
                                    // consents). Dead/expired consents keep
                                    // the dashboard's notice-driven
                                    // re-authorization triggers — the same
                                    // reason-agnostic direct-entry path.
                                    val connected = bank.connected
                                    OutlinedCard(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (connected) {
                                                    Modifier
                                                } else {
                                                    Modifier.clickable {
                                                        val defaultPsu = if (bank.psuTypes.contains("personal")) "personal"
                                                        else bank.psuTypes.firstOrNull()
                                                        viewModel.selectAspsp(bank)
                                                        if (defaultPsu != null) {
                                                            viewModel.selectPsuType(defaultPsu)
                                                        }
                                                    }
                                                }
                                            ),
                                        shape = MaterialTheme.shapes.medium,
                                        border = BorderStroke(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        ),
                                        colors = CardDefaults.outlinedCardColors(
                                            containerColor = if (isSelected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainer
                                            }
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(Dimens.md)
                                                .alpha(if (connected) 0.38f else 1f),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            BankLogo(bankName = bank.name, logoUrl = bank.logo, bic = bank.bic, contentDescription = "${bank.name} logo")

                                            Spacer(modifier = Modifier.width(Dimens.md))

                                            Column(
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Text(
                                                        text = bank.name,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.weight(1f, fill = false),
                                                    )
                                                    Spacer(modifier = Modifier.width(Dimens.sm))
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                                                    ) {
                                                        if (bank.status == "yellow" || bank.status == "red") {
                                                            BankStatusBadge(status = bank.status)
                                                        }
                                                        val countryName = countryCodeToNameMap[bank.country.uppercase()]
                                                        val displayCountry = if (countryName != null) {
                                                            "${bank.country.uppercase()} · $countryName"
                                                        } else {
                                                            bank.country.uppercase()
                                                        }
                                                        Text(
                                                            text = displayCountry,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }

                                                if (bank.bic != null) {
                                                    Spacer(modifier = Modifier.height(Dimens.xs))
                                                    Text(
                                                        text = "BIC: ${bank.bic}",
                                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = jetBrainsMonoFamily()),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }

                                                if (!connected && bank.psuTypes.isNotEmpty()) {
                                                    Spacer(modifier = Modifier.height(Dimens.sm))
                                                    Row(
                                                        horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
                                                    ) {
                                                        bank.psuTypes.sortedBy { if (it == "personal") 0 else 1 }.forEach { psu ->
                                                            val psuSelected = isSelected && viewModel.selectedPsuType == psu
                                                            FilterChip(
                                                                selected = psuSelected,
                                                                onClick = {
                                                                    viewModel.selectAspsp(bank)
                                                                    viewModel.selectPsuType(psu)
                                                                },
                                                                label = {
                                                                    Text(
                                                                        text = psu.capitalizeFirstLetter(),
                                                                        style = MaterialTheme.typography.labelSmall,
                                                                    )
                                                                },
                                                                shape = MaterialTheme.shapes.small,
                                                                colors = FilterChipDefaults.filterChipColors(
                                                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                                                    containerColor = MaterialTheme.colorScheme.surface,
                                                                    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                ),
                                                                border = FilterChipDefaults.filterChipBorder(
                                                                    enabled = true,
                                                                    selected = psuSelected,
                                                                    borderColor = MaterialTheme.colorScheme.outline,
                                                                    selectedBorderColor = MaterialTheme.colorScheme.primary,
                                                                    borderWidth = 1.dp,
                                                                    selectedBorderWidth = 1.dp,
                                                                ),
                                                            )
                                                        }
                                                    }
                                                    if (isSelected) {
                                                        val selectedPsu = viewModel.selectedPsuType
                                                        val perTypeStatus = if (selectedPsu.isNotEmpty()) {
                                                            bank.statusByPsuType?.get(selectedPsu.lowercase())
                                                        } else {
                                                            null
                                                        }
                                                        val psuStatus = perTypeStatus ?: bank.status
                                                        if (psuStatus == "yellow" || psuStatus == "red") {
                                                            Spacer(modifier = Modifier.height(Dimens.sm))
                                                            CommitmentStatusWarning(
                                                                status = psuStatus,
                                                                psuType = if (perTypeStatus != null) selectedPsu.ifEmpty { null } else null,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (connected) {
                                            // Supporting explanation (bank-connection-management
                                            // — this change's onboarding spec modification): full
                                            // quiet contrast beside the dimmed identity, honest
                                            // about WHERE the refresh lives now that the in-product
                                            // affordance exists — Settings, Bank connections, the
                                            // bank's "Refresh authorization" action. Worded, never
                                            // "Settings → Bank connections": the bundled text fonts
                                            // carry no arrow codepoints (a literal arrow renders
                                            // TOFU). Dead/expired consents keep the dashboard's
                                            // notice-driven triggers for the same path.
                                            Text(
                                                text = "Already connected — you can extend its account set by " +
                                                        "refreshing this bank's authorization under Settings, Bank connections.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(
                                                    start = Dimens.md,
                                                    end = Dimens.md,
                                                    bottom = Dimens.md,
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                            }
                        }
                    }

                    // Sandbox credentials panel: AuthProgress placement
                    // ONLY (spec) — the single point where credentials are
                    // consumed. The BankSelection placement was removed: an
                    // earlier placement would only shuffle layout while the
                    // user browses banks.
                 }
             }

            viewModel.linkError?.let { err ->
                StatusText(
                    text = err,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// ---------------------------------------------------------------
// LinkingProgressStep (task 9.1 - 9.6)
// ---------------------------------------------------------------

@Composable
private fun LinkingProgressStep(viewModel: AppViewModel) {
    val isResumeMode = viewModel.isResumeMode

    val linkUrl = viewModel.linkAuthorizationUrl

    // Open the linking tab automatically in resume mode, or after the user
    // explicitly requested a fresh linking URL via "Re-open linking page".
    var pendingAutoOpen by remember { mutableStateOf(false) }
    LaunchedEffect(linkUrl, isResumeMode, pendingAutoOpen) {
        if (linkUrl != null && (isResumeMode || pendingAutoOpen)) {
            openUrlInNewTab(linkUrl)
            viewModel.consumeLinkAuthorizationUrl()
            // The tab is open — the status can now realistically change, so
            // the poll starts here (not when the POST succeeded).
            viewModel.startLinkingSessionPoll()
            pendingAutoOpen = false
        }
    }

    // State composition per design D9 / linking-state-automation 5.1–5.5.
    // The poll state is null only outside a poll context (defensive: treat as
    // unavailable → today's manual screen).
    val pollState = viewModel.linkingPollState ?: LinkingSessionPollState.Unavailable

    // Tab-opened flag: the fresh entry (linking tab not yet opened) holds the
    // authorization URL; consuming it (opening the tab) flips the flag. The
    // forward slot and the one-liner are functions of poll state AND this
    // flag (D9 table).
    val tabOpened = linkUrl == null

    // Forward slot composition (D9 table): "Open linking page" while the tab
    // has not yet been opened (waiting/unavailable); empty in waiting once
    // opened (the manual check is hidden while polling is healthy); manual
    // check button in unconfirmed and in unavailable once opened; "Try
    // linking again" on the failure panels.
    val forward: (@Composable () -> Unit)? = when (pollState) {
        LinkingSessionPollState.Waiting,
        LinkingSessionPollState.Confirming,
        LinkingSessionPollState.Done,
        -> if (!tabOpened) {
            {
                ActionButton(
                    onClick = {
                        openUrlInNewTab(linkUrl!!)
                        viewModel.consumeLinkAuthorizationUrl()
                        // Tab opened by user gesture — start the poll now.
                        viewModel.startLinkingSessionPoll()
                    },
                    label = "Open linking page",
                )
            }
        } else {
            null // empty — spinner layout; the ball is in the other tab
        }
        LinkingSessionPollState.Unconfirmed -> {
            {
                ActionButton(
                    onClick = { viewModel.checkLinkStatus() },
                    label = "I've completed linking",
                )
            }
        }
        LinkingSessionPollState.Unavailable -> if (!tabOpened) {
            {
                ActionButton(
                    onClick = {
                        openUrlInNewTab(linkUrl!!)
                        viewModel.consumeLinkAuthorizationUrl()
                        // Tab opened by user gesture — start the poll now.
                        viewModel.startLinkingSessionPoll()
                    },
                    label = "Open linking page",
                )
            }
        } else {
            {
                ActionButton(
                    onClick = { viewModel.checkLinkStatus() },
                    label = "I've completed linking",
                )
            }
        }
        LinkingSessionPollState.Cancelled,
        LinkingSessionPollState.Failed,
        -> {
            {
                ActionButton(
                    onClick = { viewModel.relinkAccount() },
                    label = "Try linking again",
                )
            }
        }
    }

    // The one-liner switches with the tab-opened flag AND the poll state
    // (D9): the fresh entry explains the redirect and points at the forward
    // button; once the tab is open and polling is healthy, the copy explains
    // the waiting and the button's disappearance. In the states where
    // polling has STOPPED (unconfirmed, cancelled, failed, unavailable) the
    // auto-advance promise would be a lie — those get copy matching their
    // composition instead (unavailable: the resume one-liner per D9(6)).
    val oneLiner = when {
        !tabOpened -> {
            "You'll be redirected to Enable Banking's control panel to link your account. " +
                    "This verifies your identity so BankTeller can securely access your bank accounts. " +
                    "Click below to open the connection page in a new window."
        }
        pollState == LinkingSessionPollState.Waiting ||
                pollState == LinkingSessionPollState.Confirming ||
                pollState == LinkingSessionPollState.Done -> {
            "Complete the connection in the Enable Banking window. " +
                    "This page will advance automatically once confirmed."
        }
        pollState == LinkingSessionPollState.Unconfirmed -> {
            "The automatic confirmation is still pending. " +
                    "If you've completed the linking steps, continue below."
        }
        pollState == LinkingSessionPollState.Unavailable -> {
            "Account linking was started in a previous session. " +
                    "If you've completed linking in the Enable Banking control panel, " +
                    "click below to continue to authorization."
        }
        else -> { // Cancelled, Failed — the body panel carries the details
            "The linking attempt did not complete. " +
                    "See below for what happened and how to try again."
        }
    }

    WizardScaffold(
        eyebrow = viewModel.wizardFlowContext().eyebrow,
        title = "Linking your account",
        oneLiner = oneLiner,
        progress = viewModel.wizardFlowContext().progress(),
        // Add-mode (task 7.4): the back affordance abandons to the dashboard
        // (the cancel-linking touchpoint's stage write is a dead letter in
        // add-mode). Onboarding-mode keeps the existing back-to-bank-list.
        onBack = if (viewModel.isAddMode) {
            { viewModel.exitAddMode() }
        } else {
            { viewModel.cancelLinking() }
        },
        backLabel = if (viewModel.isAddMode) "Back to dashboard" else "Back to bank list",
        backServerAction = true, // POST cancel-linking — disable while in flight
        forward = forward,
    ) {
        // Commitment warning (advisory, D6 touchpoint 2/4): top of the LinkingProgress
        // frame when the selected psu_type's status is non-green — linking uses the same
        // per-bank mechanisms as authorization, so the same advisory warning is warranted.
        // psu_type is already fixed at bank selection, so the type-specific copy applies.
        // Unchanged placement per aspsp-availability-status touchpoint 2 (5.5).
        val aspsp = viewModel.selectedAspsp
        val selectedPsu = viewModel.selectedPsuType
        val perTypeStatus = if (selectedPsu.isNotEmpty()) {
            aspsp?.statusByPsuType?.get(selectedPsu.lowercase())
        } else {
            null
        }
        val psuStatus = perTypeStatus ?: aspsp?.status
        if (psuStatus == "yellow" || psuStatus == "red") {
            CommitmentStatusWarning(
                status = psuStatus,
                psuType = if (perTypeStatus != null) selectedPsu.ifEmpty { null } else null,
            )
            // No explicit spacer here: WizardScaffold's content column already
            // applies spacedBy(Dimens.lg) between children — an extra Spacer
            // would stack on top of it (lg + md + lg ≈ 64dp gap).
        }

        // Flow-level error banner (linking-flow errors only — 5.3 spec):
        // link-status check failures / linking-page errors, rendered with the
        // design-system DecisionBox banner pattern. Authorization failures
        // route to AuthProgress and never render here.
        viewModel.linkError?.let { err ->
            DecisionBox(
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            ) {
                StatusText(
                    text = err,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }

        if (viewModel.linkStatusChecking) {
            WaitingIndicator.Inline()
        }

        when (pollState) {
            LinkingSessionPollState.Waiting,
            LinkingSessionPollState.Done,
            -> {
                if (!tabOpened) {
                    // Fresh entry: the forward slot carries the "Open linking
                    // page" primary button (set above); the body explains the
                    // new-tab mechanics (Tier 2 explanation).
                    Text(
                        text = "Linking happens in a new tab — it stays open while you sign in at your bank.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // Waiting layout (5.1): spinner, heading, reassurance copy,
                    // re-open affordance in a Tier-4 info box. Empty forward
                    // slot (set above). No close-tab claims (D10).
                    WaitingIndicator.Zone(verticalPadding = Dimens.lg)
                    StatusText(
                        text = "Waiting for you to complete the linking steps…",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Take as long as you need — this page will continue automatically once linking is confirmed.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinkingReopenBox(
                        onReopen = {
                            pendingAutoOpen = true
                            viewModel.relinkAccount()
                        },
                    )
                }
            }
            LinkingSessionPollState.Confirming -> {
                // 5.2: the same spinner layout as waiting, but the heading and
                // reassurance switch to the completed-but-confirming copy —
                // the waiting copy is stale once the user has completed their
                // part. Forward slot empty (set above); the re-open affordance
                // stays available (re-opening the linking page re-enters EB's
                // AuthDone redirect — the recovery path when the tab was
                // closed before the EB callback fired). The SPA keeps its
                // normal poll cadence (the state is not terminal — the server
                // owns the retry schedule).
                WaitingIndicator.Zone(verticalPadding = Dimens.lg)
                StatusText(
                    text = "Linking completed — confirming the connection…",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "This usually takes just a few seconds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinkingReopenBox(
                    onReopen = {
                        pendingAutoOpen = true
                        viewModel.relinkAccount()
                    },
                )
            }
            LinkingSessionPollState.Unconfirmed -> {
                // 5.3: manual check button in the forward slot (set above) +
                // honest explainer that the automatic confirmation did not
                // succeed within its retry window (the server attempted for
                // 2 minutes); spinner hidden.
                Text(
                    text = "The automatic confirmation did not succeed within its retry window " +
                            "(the server attempted for 2 minutes). If you've finished the linking " +
                            "steps, check manually below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinkingReopenBox(
                    onReopen = {
                        pendingAutoOpen = true
                        viewModel.relinkAccount()
                    },
                )
            }
            LinkingSessionPollState.Cancelled,
            LinkingSessionPollState.Failed,
            -> {
                // 5.3: error-tinted DecisionBox failure panel mirroring the
                // AuthProgress failure pattern, keyed on the error kind
                // (cancelled vs technical). Only "Try linking again" (forward
                // slot, set above) — no re-open affordance on failure panels.
                LinkingFailurePanel(kind = if (pollState == LinkingSessionPollState.Cancelled) "cancelled" else "technical")
            }
            LinkingSessionPollState.Unavailable -> {
                // 5.4: silently render the static manual screen composed
                // mode-dependently — no error banner. Fresh mode: the forward
                // slot carries "Open linking page" (set above) + this new-tab
                // explainer; resume/re-open mode (tab previously opened):
                // re-open quiet action + manual check button in the forward
                // slot (set above).
                if (!tabOpened) {
                    Text(
                        text = "Linking happens in a new tab — it stays open while you sign in at your bank.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LinkingReopenBox(
                        onReopen = {
                            pendingAutoOpen = true
                            viewModel.relinkAccount()
                        },
                    )
                }
            }
        }
    }
}

/**
 * Tier-4 info box with the "Re-open linking page" quiet action
 * (linking-state-automation 5.1): the accidental-close recovery affordance,
 * available in the waiting, confirming, unconfirmed, and unavailable states —
 * never on the failure panels. Re-opening never interrupts the polling loop.
 */
@Composable
private fun LinkingReopenBox(onReopen: () -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        colors = CardDefaults.outlinedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(Dimens.md),
            verticalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            Text(
                text = "Closed the window by accident?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            QuietActionButton(
                onClick = onReopen,
                label = "Re-open linking page",
            )
        }
    }
}

/**
 * Failure panel for the cancelled/failed linking poll states (5.3): the same
 * error-tinted DecisionBox structure as the AuthProgress failure panel,
 * keyed on the linking error kind — `cancelled` (user cancellation copy
 * family) vs `technical` (server-disruption copy family), per design D8/D9.
 */
@Composable
private fun LinkingFailurePanel(kind: String) {
    val error = MaterialTheme.colorScheme.error

    val title: String
    val body: String
    val guidance: String
    when (kind) {
        "cancelled" -> {
            title = "Linking cancelled"
            body = "The linking was cancelled at the bank or consent screen before it was completed. No accounts were linked and no data was shared."
            guidance = "If this was unintended, you can try linking again. You can also pick a different bank."
        }
        else -> {
            title = "Linking could not be completed"
            body = "You did nothing wrong — this is usually a temporary disruption on Enable Banking's or the bank's side."
            guidance = "You can try linking again in a few moments, or return to the bank list to connect another institution."
        }
    }

    DecisionBox(
        tint = error,
        borderColor = error,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = error,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = error,
            )
        }
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = guidance,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------
// AuthProgressStep (task 10.1 - 10.4)
// ---------------------------------------------------------------

/**
 * Account-selection consequence instruction (spec: onboarding — SPA
 * AuthProgress step, account-selection consequence): trailing copy inside
 * the consent guidance card for the INITIAL-SETUP and ADD-BANK flows.
 * Integrated into the guidance card, NOT a standalone DecisionBox —
 * nothing is at stake in these flows, and a warning-tier box would create
 * unearned alarm and banner fatigue (a Tier 3 DecisionBox is reserved
 * for consequential choices where stored data is at risk — the
 * re-authorization flow's [accountSelectionNoticeBody]).
 */
internal val selectionConsequenceInstruction =
    "Then select every account you want to track in BankTeller and click \"Grant authorization\". " +
            "To add more accounts later, you will need to authorize this bank again."

/**
 * Re-authorization replacement-notice body (spec: onboarding — SPA
 * AuthProgress step): the elevated brass `ACCOUNT SELECTION NOTICE`
 * DecisionBox copy for re-authorization with stored accounts — the
 * selection at the bank REPLACES the connected accounts, so every account
 * the user still wants must stay checked.
 */
internal val accountSelectionNoticeBody =
    "Your selection at the bank will replace your connected accounts for this bank. " +
            "Keep all accounts checked that you still want to see in BankTeller."

/**
 * Back-affordance wrapper for the auth-progress step (task 8.25 amendment,
 * spec scenario "Canceling from the wizard closes the popup"): every back
 * path at this step — within-flow back ("Choose a different bank") and
 * abandon-to-dashboard (add-mode, re-auth) — first performs the
 * marker-guarded popup close, because canceling in-app ends the popup's
 * job. The attempt consumes the open-state marker, so a later Continue
 * opens a FRESH popup instead of re-focusing a dead one.
 */
internal fun authProgressBackAction(
    closePopup: () -> Boolean = ::closeSandboxCredentialsPopupIfOpen,
    action: () -> Unit,
): () -> Unit = {
    closePopup()
    action()
}

@Composable
private fun AuthProgressStep(viewModel: AppViewModel) {
    val authRedirectUrl = viewModel.authRedirectUrl
    val authFailed = viewModel.authFailed

    // Retry follow-through (spec: sandbox credentials popup route —
    // auto-open): a retry Continue (failure state or cold-boot restore)
    // fires POST /api/auth and — on success — redirects WITHOUT requiring a
    // second click. The retry click handlers below arm this effect; the
    // first-time flow never arms it (unify-auth-flow: AuthProgress is
    // already displayed when the initial request's URL arrives — navigate-
    // first — but the redirect still waits for the user's explicit
    // Continue), so the consent explainer stays visible until that click.
    var redirectArmed by remember { mutableStateOf(false) }
    LaunchedEffect(authRedirectUrl) {
        if (redirectArmed && authRedirectUrl != null) {
            redirectArmed = false
            redirectTo(authRedirectUrl)
            viewModel.consumeAuthRedirectUrl()
        }
    }

    // Re-authorization presentation (task 10.2): title, one-liner, and back
    // action are flow-dependent. The back action in re-auth mode is a
    // "Back to dashboard" abandon — NEVER "Choose a different bank" (bank
    // selection blocks the bank being re-authorized). Non-re-auth flows keep
    // the existing wording/behavior unchanged.
    val flow = viewModel.wizardFlowContext()
    val isReAuth = viewModel.isReAuthMode
    val reAuthBankName = viewModel.reAuthBank?.name?.takeIf { it.isNotBlank() }

    WizardScaffold(
        eyebrow = flow.eyebrow,
        title = when {
            isReAuth && reAuthBankName != null -> "Re-authorize $reAuthBankName"
            isReAuth -> "Re-authorize your bank"
            else -> "Authorizing session"
        },
        oneLiner = if (isReAuth) {
            "You'll be redirected to your bank's secure page to renew account access. " +
                    "Here's what to expect:"
        } else {
            "You'll be redirected to your bank's secure page to grant account access. " +
                    "Here's what to expect:"
        },
        progress = flow.progress(),
        // D7: back affordance once authorization has started — "Choose a
        // different bank" aborts via the cancel-linking flow (clears the
        // one-shot authError and returns to the bank list). In the
        // transitional no-stage-bank failure state it is the ONLY path
        // forward (see forward slot below).
        // Add-mode (task 7.4): the back affordance abandons to the dashboard.
        // Re-auth mode (task 10.2): same dashboard abandon — bank selection
        // would block the bank being re-authorized.
        // Task 8.25 amendment: every back path first closes an open
        // credentials popup (marker-guarded attempt) — canceling in-app
        // ends the popup's job.
        onBack = when {
            isReAuth -> authProgressBackAction { viewModel.exitReAuthMode() }
            viewModel.isAddMode -> authProgressBackAction { viewModel.exitAddMode() }
            else -> authProgressBackAction { viewModel.cancelLinking() }
        },
        backLabel = if (isReAuth || viewModel.isAddMode) "Back to dashboard" else "Choose a different bank",
        backServerAction = true, // POST cancel-linking — disable while in flight
        forward = {
            // D6 footprint rule: the button stays mounted at all times.
            // While POST /api/auth is in flight, LocalActionBusy disables it
            // automatically; once the redirect URL arrives, the domain
            // condition (authRedirectUrl != null) enables it.
            //
            // unify-auth-flow D1/D2 (navigate-first): every in-session entry
            // (sandbox / already-linked / resume selection, LinkingProgress
            // automatic and manual completion, re-authorization, retry) now
            // DISPLAYS this step before POST /api/auth begins — the initial
            // request's wait is observed HERE, on the same
            // [AuthProgressForwardButton] the retry/cold-stage paths already
            // use: mounted readable content, disabled with the leading
            // in-button spinner + "Contacting <Bank>…" tooltip while pending,
            // enabled label-only Continue once the URL is armed. The shared
            // auth target ([AppViewModel.authRetryBank]) falls back to the
            // current bank-list selection, so a first-time add/onboarding
            // entry has a mounted forward action while its request is in
            // flight. Success only arms the URL — no automatic redirect on a
            // first entry (the explicit Continue gesture below consumes it).
            //
            // persist-onboarding-view-position 5.4: the "Continue to your bank"
            // retry is re-surfaced in the failure state whenever the attempted
            // bank triple (stage_bank, incl. psu_type) is known — retryAuth()
            // fires a fresh POST /api/auth with the attempted type. Transitional
            // fallback (no stage bank stored — pre-change cookie): the forward
            // slot renders nothing; "Choose a different bank" (back slot) is the
            // path forward, and the resume card re-confirms the account type.
            // Re-auth mode (task 9.3): the pre-selected re-authorization bank
            // is the retry source (authRetryBank prefers it over the stage
            // bank) — the step works with the pre-selected bank without any
            // bank-list selection.
            //
            // Task 8.7 (auto-open): in the SANDBOX environment the click
            // opens the sandbox-credentials popup FIRST — synchronously, in
            // the click handler, before any async work — so the user
            // activation is spent on window.open (awaiting POST /api/auth
            // first would consume the gesture and popup blockers would
            // suppress the window). The deterministic window name
            // re-focuses an already-open popup instead of duplicating it.
            //
            // D10 (SANDBOX catalog gating race fix): the button stays mounted
            // but its ENABLEMENT is gated on the sandbox bank being resolvable
            // while the ASPSP catalog is still Loading — otherwise the click's
            // popup resolution can no-op and redirect without the credentials.
            // The gating releases the moment the catalog leaves Loading (Loaded
            // or Error) so a catalog failure never dead-ends the step.
            //
            // D10 revision 2 (single feedback location — the button): BOTH
            // waits (catalog flight in SANDBOX, POST /api/auth in flight in
            // every environment) ride the forward button's own leading brass
            // ring (ActionButton.wait), differentiated only by tooltip copy.
            // There is no placeholder card and no reserved status row — the
            // first revision's two-spinner layout was withdrawn after review.
            val retryBank = viewModel.authRetryBank
            val retryPsuType = retryBank?.psuType
            val sandboxGating = authProgressSandboxGatingActive(viewModel)
            val authInFlight = viewModel.isLoading && authRedirectUrl == null && retryBank != null
            val waitCopy = when {
                sandboxGating -> "Loading bank details…"
                authInFlight -> authProgressContactBankName(viewModel)
                    ?.let { "Contacting $it…" }
                    ?: "Contacting your bank…"
                else -> null
            }
            if (authFailed) {
                if (retryBank != null && !retryPsuType.isNullOrBlank()) {
                    AuthProgressForwardButton(
                        onClick = {
                            maybeOpenSandboxCredentialsPopup(viewModel)
                            redirectArmed = true
                            viewModel.retryAuth()
                        },
                        label = "Continue to your bank",
                        enabled = !sandboxGating,
                        waitCopy = waitCopy,
                    )
                }
            } else if (authRedirectUrl != null) {
                AuthProgressForwardButton(
                    onClick = {
                        maybeOpenSandboxCredentialsPopup(viewModel)
                        authRedirectUrl?.let {
                            redirectTo(it)
                            viewModel.consumeAuthRedirectUrl()
                        }
                    },
                    label = "Continue to your bank",
                    enabled = !sandboxGating,
                    waitCopy = waitCopy,
                )
            } else if (retryBank != null && !retryPsuType.isNullOrBlank()) {
                // Initial request in flight (unify-auth-flow D2 — the step is
                // already displayed, navigate-first) OR the non-failure stage
                // restore (route auth_progress, no in-memory authRedirectUrl
                // on cold boot): the mounted forward button waits inside its
                // own content while POST /api/auth is pending (disabled via
                // LocalActionBusy, in-button spinner + tooltip), and on the
                // cold-boot restore the click initiates a fresh POST
                // /api/auth with the stored bank triple (user-initiated — the
                // no-auto-start rule is not violated) and follows through to
                // the redirect on success.
                AuthProgressForwardButton(
                    onClick = {
                        maybeOpenSandboxCredentialsPopup(viewModel)
                        redirectArmed = true
                        viewModel.retryAuth()
                    },
                    label = "Continue to your bank",
                    enabled = !sandboxGating,
                    waitCopy = waitCopy,
                )
            }
        },
    ) {
        // Failure state (cold entry): display the failure BEFORE any new
        // authorization attempt (display-before-clear ordering — POST /api/auth
        // clears auth_error at attempt start).
        if (authFailed) {
            AuthFailurePanel(viewModel)
        }

        // Sandbox credentials panel (task 8.5/8.7, design D10 revision 2):
        // above the consent explainer, PERSISTING across auth retries
        // (alongside the failure panel above). The footer carries the auto-open
        // note — the Continue button opens this content in a popup on click.
        // During catalog flight the slot renders NOTHING (the wait lives in the
        // forward button's leading ring); it renders the credentials panel on
        // resolution and the catalog-failure card on Error/null (the manual
        // docs path).
        if (viewModel.registrationEnvironment == "SANDBOX") {
            SandboxCredentialsPanelSlot(
                bank = authProgressSandboxBank(viewModel),
                catalogLoading = viewModel.aspspsState is AspspsState.Loading,
                showAutoOpenNote = true,
            )
        }

        // Commitment warning (advisory, D6 touchpoint 2): above the consent box
        // when the selected psu_type's status is non-green. In re-auth mode the
        // pre-selected bank's catalog entry resolves the status.
        val aspsp = viewModel.reAuthBankAspsp ?: viewModel.selectedAspsp
        val selectedPsu = viewModel.selectedPsuType
        val perTypeStatus = if (selectedPsu.isNotEmpty()) {
            aspsp?.statusByPsuType?.get(selectedPsu.lowercase())
        } else {
            null
        }
        val psuStatus = perTypeStatus ?: aspsp?.status
        if (psuStatus == "yellow" || psuStatus == "red") {
            Spacer(modifier = Modifier.height(Dimens.sm))
            CommitmentStatusWarning(
                status = psuStatus,
                psuType = if (perTypeStatus != null) selectedPsu.ifEmpty { null } else null,
            )
        }

        // Replacement explainer (task 9.3): re-authorization of a bank with
        // stored accounts REPLACES its account selection — a brass Tier-3
        // DecisionBox (12% brass wash + 3dp brass left border) directly
        // above the consent guidance card. Rendered only when the
        // re-authorized bank carries stored accounts (a bank without stored
        // accounts has no previous selection to replace).
        if (isReAuth && viewModel.reAuthBank?.hasStoredAccounts == true) {
            Spacer(modifier = Modifier.height(Dimens.sm))
            val brass = LocalBankTellerColors.current.brass
            val brassText = LocalBankTellerColors.current.brassText
            DecisionBox(
                // Two-state brass: gold wash, bronze sideline (accessibility D2).
                tint = brass,
                borderColor = brassText,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "ACCOUNT SELECTION NOTICE",
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.15.sp),
                    // Two-state brass: the notice headline is TEXT → bronze.
                    color = brassText,
                )
                Spacer(modifier = Modifier.height(Dimens.xs))
                Text(
                    text = accountSelectionNoticeBody,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            colors = CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(Dimens.md),
                verticalArrangement = Arrangement.spacedBy(Dimens.sm),
            ) {
                Text(
                    text = "Your bank's consent page",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                HorizontalDivider()

                Text(
                    text = "Make sure all three access categories are checked:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                ConsentItem("Accounts", "Access to your account information")
                ConsentItem("Account balances", "Access to view your balances")
                ConsentItem("Transactions", "Access to your transaction history")

                Spacer(modifier = Modifier.height(Dimens.xs))

                // Account-selection guidance (spec: onboarding — SPA
                // AuthProgress step): the selection instruction and its
                // consequence form ONE paragraph at the card's text tier
                // (labelSmall/onSurfaceVariant — typographic consistency
                // within the card). Re-authorization keeps the plain
                // selection sentence here and carries the consequence in
                // the elevated brass ACCOUNT SELECTION NOTICE above
                // instead (stored data is at risk there; here nothing is).
                Text(
                    text = if (isReAuth) {
                        "Then select the accounts you want to connect and click \"Grant authorization\"."
                    } else {
                        selectionConsequenceInstruction
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DecisionBox(
            tint = LocalBankTellerColors.current.emerald.copy(alpha = 0.12f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "BankTeller will never transfer money without your explicit approval.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        // Flow-level error pattern: a failed retry (POST /api/auth error) is
        // shown here so the user can see why the redirect did not fire.
        viewModel.linkError?.let { err ->
            StatusText(
                text = err,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/**
 * Opens the sandbox-credentials popup (task 8.7) when the wizard runs in the
 * SANDBOX environment and the auth target bank is known. Called synchronously
 * inside the "Continue to your bank" click handler — FIRST, before any async
 * work (retryAuth / redirect) — so the user-activation gesture is spent on
 * window.open; awaiting the auth call first would let popup blockers suppress
 * the window. The deterministic window name ("bankteller_sandbox_credentials",
 * see the Platform seam) re-focuses an already-open popup instead of
 * duplicating it.
 */
private fun maybeOpenSandboxCredentialsPopup(viewModel: AppViewModel) {
    if (viewModel.registrationEnvironment != "SANDBOX") return
    val bank = authProgressSandboxBank(viewModel) ?: return
    // Credential-less banks skip the auto-open entirely (spec): the SPA
    // already knows from the bank-list data that the bank carries no sandbox
    // users — its authorization page needs nothing typed, so there are no
    // credentials to keep visible across the redirect. The handler proceeds
    // directly to the auth request and redirect.
    if (sandboxCredentialsVariant(bank) != SandboxCredentialsVariant.CREDENTIALS) return
    openSandboxCredentialsPopup(buildSandboxCredentialsPopupUrl(bank.name, bank.country))
}

/**
 * Resolves the bank whose sandbox credentials the AuthProgress step is
 * authorizing: the re-authorization bank (looked up in the loaded bank list
 * — task 9.3) when a re-auth flow is active, otherwise the current selection
 * when present, otherwise the stage bank (cold boot after an auth failure —
 * the selection may not be re-populated) looked up in the loaded bank list
 * by exact {name, country} match.
 */
private fun authProgressSandboxBank(viewModel: AppViewModel): Aspssp? {
    viewModel.reAuthBankAspsp?.let { return it }
    viewModel.selectedAspsp?.let { return it }
    val stageBank = viewModel.stageBankFromState ?: return null
    val loaded = viewModel.aspspsState as? AspspsState.Loaded ?: return null
    return loaded.aspsps.firstOrNull {
        it.name == stageBank.aspspName && it.country == stageBank.aspspCountry
    }
}

/**
 * D10 SANDBOX catalog gating predicate (race fix): true while the AuthProgress
 * forward button must stay DISABLED because the sandbox bank cannot be
 * resolved and the ASPSP catalog is still `Loading`. The click-time popup
 * resolution ([authProgressSandboxBank]) is null in that window, so an enabled
 * button would redirect WITHOUT the account prompt opening.
 *
 * Releases (returns false) as soon as the catalog leaves `Loading` — both
 * `Loaded` (the bank may or may not be present) and `Error` — so a catalog
 * failure never dead-ends the step: the manual docs path stays operable and
 * the failure card carries the caveat.
 *
 * Pure state-machine predicate (consumed by the AuthProgress forward action);
 * exposed `internal` so [AppViewModelTest] can pin the gating at the
 * state-machine level (rendered Compose inspection is manual).
 */
internal fun authProgressSandboxGatingActive(viewModel: AppViewModel): Boolean =
    viewModel.registrationEnvironment == "SANDBOX" &&
        viewModel.aspspsState is AspspsState.Loading &&
        authProgressSandboxBank(viewModel) == null

/**
 * The bank name the in-flight status row names ("Contacting <Bank Name>…",
 * D10): the re-authorization bank, the in-list selection, or the cold-boot
 * stage bank, in that order. Null when unknown → the status row falls back to
 * "Contacting your bank…".
 */
private fun authProgressContactBankName(viewModel: AppViewModel): String? =
    viewModel.reAuthBank?.name?.takeIf { it.isNotBlank() }
        ?: viewModel.selectedAspsp?.name?.takeIf { it.isNotBlank() }
        ?: viewModel.stageBankFromState?.aspspName?.takeIf { it.isNotBlank() }

/**
 * The AuthProgress forward action with the D10 revision-2 wait treatment: the
 * button stays mounted at all times (footprint rule — gating affects [enabled]
 * only). The wait feedback rides INSIDE the button as a leading brass ring
 * ([ActionButton.wait]); a [waitCopy] is wrapped as a [TooltipBox] on the same
 * button ONLY while a wait state disables it (tooltip justification principle
 * — never on the enabled button). The established tooltip mechanism
 * ([TooltipBox] + [PlainTooltip]). The wait copy is also handed to
 * [ActionButton.waitDescription] as the disabled-state description.
 */
@Composable
private fun AuthProgressForwardButton(
    onClick: () -> Unit,
    label: String,
    enabled: Boolean,
    waitCopy: String?,
) {
    val waiting = waitCopy != null
    if (waitCopy != null) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = {
                PlainTooltip {
                    Text(waitCopy)
                }
            },
            state = rememberTooltipState(),
        ) {
            ActionButton(
                onClick = onClick,
                label = label,
                enabled = enabled,
                wait = waiting,
                waitDescription = waitCopy,
            )
        }
    } else {
        ActionButton(
            onClick = onClick,
            label = label,
            enabled = enabled,
        )
    }
}

/**
 * Failure display for the AuthProgress step (cold entry after an auth-callback
 * failure). Renders the designer-specified variant copy keyed on auth_error_kind,
 * the optional status-enrichment line (technical variant, non-green selected type),
 * and the "Authorization ID: <id>" mono footer. The raw error value is never rendered.
 */
@Composable
private fun AuthFailurePanel(viewModel: AppViewModel) {
    val kind = viewModel.authErrorKind
    val error = MaterialTheme.colorScheme.error
    // Shared kind-based copy selection (see AuthFailureCopy.kt) — kept in
    // sync with the dashboard add-flow failure notice (task 7.5).
    val copy = authFailureCopy(kind)

    DecisionBox(
        tint = error,
        borderColor = error,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            Icon(
                imageVector = Icons.Filled.Error,
                contentDescription = null,
                tint = error,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = copy.title,
                style = MaterialTheme.typography.titleMedium,
                color = error,
            )
        }
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = copy.body,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (kind == "technical") {
            val enrichment = technicalStatusEnrichment(viewModel)
            if (enrichment != null) {
                Spacer(modifier = Modifier.height(Dimens.xs))
                Text(
                    text = enrichment,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = copy.guidance,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        viewModel.authorizationId?.let { id ->
            Spacer(modifier = Modifier.height(Dimens.sm))
            Text(
                text = "Authorization ID: $id",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = jetBrainsMonoFamily()),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Status-enrichment line for the technical failure variant (D6 touchpoint 3):
 * "[Bank] is currently reporting [possible issues|major issues]."
 * AMENDED (oracle F3): rendered only when the attempted account type is KNOWN
 * and its current status is non-green. On cold entry the attempted psu_type is
 * unknown (selected_bank.psu_type is null) → no enrichment line (advisory-only
 * degradation); BankTeller never guesses the type. Post
 * persist-onboarding-view-position the stage bank's type will key it.
 */
private fun technicalStatusEnrichment(viewModel: AppViewModel): String? {
    val aspsp = viewModel.selectedAspsp
    val bankName = aspsp?.name ?: viewModel.selectedBankFromState?.aspspName ?: return null
    val selectedPsu = viewModel.selectedPsuType
    if (selectedPsu.isEmpty()) return null
    val status = aspsp?.statusByPsuType?.get(selectedPsu.lowercase()) ?: return null
    val wording = when (status) {
        "yellow" -> "possible issues"
        "red" -> "major issues"
        else -> return null
    }
    return "$bankName is currently reporting $wording."
}

@Composable
private fun ConsentItem(title: String, description: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "-",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.width(Dimens.sm))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun String.capitalizeFirstLetter(): String =
    replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

/**
 * Advisory status badge for bank list and selection cards.
 * Yellow: "Issues" with a Warning icon (brass).
 * Red: "Outage" with an Error icon (danger).
 * Green or absent: renders nothing.
 * Tooltip copy: yellow "Possible issues", red "Major issues".
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankStatusBadge(status: String) {
    val isYellow = status == "yellow"
    val isRed = status == "red"
    if (!isYellow && !isRed) return

    val brass = LocalBankTellerColors.current.brass
    val brassText = LocalBankTellerColors.current.brassText
    val error = MaterialTheme.colorScheme.error
    // Two-state brass: the yellow badge's "Issues" label and glyph are
    // TEXT/glyph carriers → bronze; the 12% wash stays ornament gold.
    val textColor = if (isYellow) brassText else error
    val bgColor = if (isYellow) brass.copy(alpha = 0.12f) else error.copy(alpha = 0.12f)
    val label = if (isYellow) "Issues" else "Outage"
    val tooltip = if (isYellow) "Possible issues" else "Major issues"
    val icon = if (isYellow) Icons.Filled.Warning else Icons.Filled.Error

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = {
            PlainTooltip {
                Text(tooltip)
            }
        },
        state = rememberTooltipState(),
    ) {
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .background(bgColor)
                .padding(horizontal = Dimens.xs, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.xs),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = textColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = textColor,
            )
        }
    }
}

/**
 * Advisory DecisionBox rendered at commitment points (resume card, bank card, AuthProgress)
 * when the selected PSU type (or the bank overall) is in a non-green availability status.
 */
@Composable
private fun CommitmentStatusWarning(
    status: String,
    psuType: String?,
    modifier: Modifier = Modifier,
) {
    val isYellow = status == "yellow"
    val isRed = status == "red"
    if (!isYellow && !isRed) return

    val tint = if (isYellow) LocalBankTellerColors.current.brass else MaterialTheme.colorScheme.error
    // Two-state brass: the yellow headline is TEXT → bronze; the wash and
    // the 18dp warning glyph keep the ornament token.
    val headlineColor = if (isYellow) LocalBankTellerColors.current.brassText else MaterialTheme.colorScheme.error
    val headline = if (isYellow) {
        "Bank reporting possible issues"
    } else {
        "Bank reporting major issues"
    }
    val icon = if (isYellow) Icons.Filled.Warning else Icons.Filled.Error
    val body = if (isYellow) {
        if (!psuType.isNullOrEmpty()) {
            "Connecting may take longer than usual or fail temporarily for $psuType accounts. You can still proceed or choose another bank."
        } else {
            "Connecting may take longer than usual or fail temporarily. You can still proceed or choose another bank."
        }
    } else {
        if (!psuType.isNullOrEmpty()) {
            "Authorizations for $psuType accounts at this bank are currently failing. We recommend choosing a different bank or trying again later."
        } else {
            "Authorizations for this bank are currently failing. We recommend choosing a different bank or trying again later."
        }
    }

    DecisionBox(
        tint = tint,
        // Two-state brass: bronze sideline on the brass variant; the
        // error variant keeps the danger sideline.
        borderColor = if (isYellow) LocalBankTellerColors.current.brassText else tint,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Dimens.sm),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                // Two-state brass on the yellow wash mount: the glyph reads
                // bronze when the tier is brass (the gold glyph on its own
                // wash over sc measured 2.9969:1, under 3:1 — the D2
                // sideline precedent, applied to the glyph carrier);
                // the danger tier keeps the error token.
                tint = if (isYellow) LocalBankTellerColors.current.brassText else tint,
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = headlineColor,
            )
        }
        Spacer(modifier = Modifier.height(Dimens.xs))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

// ---------------------------------------------------------------
// Shared composables & helpers
// ---------------------------------------------------------------

/**
 * A single environment radio option with a label and description.
 */
@Composable
private fun EnvironmentOption(
    label: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.Top,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
        )
        Spacer(modifier = Modifier.width(Dimens.sm))
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * Extract the scheme + host portion from a URL (strip the path).
 * Falls back to the raw URL if parsing fails.
 */
private fun deriveHost(url: String): String {
    return try {
        val protocol = if (url.startsWith("https://")) "https://"
        else if (url.startsWith("http://")) "http://"
        else return url

        val afterProtocol = url.removePrefix(protocol)
        val slashIndex = afterProtocol.indexOf('/')
        val host = if (slashIndex >= 0) afterProtocol.substring(0, slashIndex) else afterProtocol
        "$protocol$host"
    } catch (_: Exception) {
        url
    }
}
