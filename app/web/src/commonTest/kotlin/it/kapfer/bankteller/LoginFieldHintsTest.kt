package it.kapfer.bankteller

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the HTML `autocomplete` tokens the login screen hands to the browser's
 * text-input element (fourth-round review: the login fields must carry
 * credential semantics instead of generic free-text semantics).
 *
 * Pure string mapping — no browser, no ViewModel (the jvmTest hermeticity bar).
 */
class LoginFieldHintsTest {

    @Test
    fun usernameFieldCarriesUsernameAutocompleteToken() {
        assertEquals(
            "username",
            loginCredentialAutocompleteToken(LoginCredentialField.Username),
        )
    }

    @Test
    fun passwordFieldCarriesCurrentPasswordAutocompleteToken() {
        assertEquals(
            "current-password",
            loginCredentialAutocompleteToken(LoginCredentialField.Password),
        )
    }
}