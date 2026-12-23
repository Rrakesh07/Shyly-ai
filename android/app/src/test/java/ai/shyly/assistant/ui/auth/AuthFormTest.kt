package ai.shyly.assistant.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthFormTest {

    // --- Email format -------------------------------------------------------

    @Test fun acceptsOrdinaryAndTaggedAddresses() {
        assertTrue(AuthForm.isValidEmail("rakesh@example.com"))
        assertTrue(AuthForm.isValidEmail("first.last+shyly@mail.example.co.uk"))
        assertTrue(AuthForm.isValidEmail("a_b-c%d@sub-domain.example.org"))
        assertTrue(AuthForm.isValidEmail("  padded@example.com  "))
    }

    @Test fun rejectsMalformedAddresses() {
        val invalid = listOf(
            "",
            "   ",
            "no-at-sign.example.com",
            "two@@example.com",
            "spaces in@example.com",
            "missing-tld@example",
            "one-letter-tld@example.c",
            "@example.com",
            "rakesh@",
            "rakesh@.com",
            "rakesh@example..com",
            ".rakesh@example.com",
            "rakesh.@example.com",
            "ra..kesh@example.com",
            "rakesh@-example.com",
            "rakesh@example-.com",
            "rakesh@example.com.",
        )
        invalid.forEach { assertFalse("expected invalid: <$it>", AuthForm.isValidEmail(it)) }
    }

    @Test fun emailErrorDistinguishesEmptyFromInvalid() {
        assertEquals("Enter your email address.", AuthForm.emailError(""))
        assertEquals("Enter your email address.", AuthForm.emailError("   "))
        assertEquals("Enter a valid email address.", AuthForm.emailError("not-an-email"))
        assertNull(AuthForm.emailError("rakesh@example.com"))
    }

    @Test fun normalizeEmailTrimsWhitespace() {
        assertEquals("rakesh@example.com", AuthForm.normalizeEmail("  rakesh@example.com\n"))
    }

    // --- Password rules -----------------------------------------------------

    @Test fun signUpRequiresMinimumPasswordLength() {
        assertEquals(
            "Your password must be at least 6 characters.",
            AuthForm.passwordError("12345", AuthMode.CREATE_ACCOUNT),
        )
        assertNull(AuthForm.passwordError("123456", AuthMode.CREATE_ACCOUNT))
        assertNull(AuthForm.passwordError("a much longer passphrase", AuthMode.CREATE_ACCOUNT))
    }

    @Test fun signInOnlyRequiresANonEmptyPassword() {
        // A short legacy password must reach the backend, not be pre-judged.
        assertNull(AuthForm.passwordError("123", AuthMode.SIGN_IN))
        assertEquals("Enter your password.", AuthForm.passwordError("", AuthMode.SIGN_IN))
        assertEquals("Enter your password.", AuthForm.passwordError("", AuthMode.CREATE_ACCOUNT))
    }

    // --- Whole-form validation ----------------------------------------------

    @Test fun validateReportsBothFieldsAndValidity() {
        val both = AuthForm.validate("", "", AuthMode.CREATE_ACCOUNT)
        assertEquals("Enter your email address.", both.emailError)
        assertEquals("Enter your password.", both.passwordError)
        assertFalse(both.isValid)

        val shortPassword = AuthForm.validate("rakesh@example.com", "123", AuthMode.CREATE_ACCOUNT)
        assertNull(shortPassword.emailError)
        assertEquals("Your password must be at least 6 characters.", shortPassword.passwordError)
        assertFalse(shortPassword.isValid)

        val ok = AuthForm.validate("rakesh@example.com", "123456", AuthMode.CREATE_ACCOUNT)
        assertTrue(ok.isValid)
        assertTrue(AuthForm.isFormValid("rakesh@example.com", "123456", AuthMode.SIGN_IN))
        assertFalse(AuthForm.isFormValid("rakesh@example.com", "", AuthMode.SIGN_IN))
    }

    // --- Submit-enabled logic ------------------------------------------------

    @Test fun submitEnabledOnlyWhenFilledAndNotSigningIn() {
        assertTrue(AuthForm.isSubmitEnabled("rakesh@example.com", "secret", signingIn = false))
        // Filled but invalid stays tappable so the tap can show field errors.
        assertTrue(AuthForm.isSubmitEnabled("not-an-email", "x", signingIn = false))
        assertFalse(AuthForm.isSubmitEnabled("", "secret", signingIn = false))
        assertFalse(AuthForm.isSubmitEnabled("   ", "secret", signingIn = false))
        assertFalse(AuthForm.isSubmitEnabled("rakesh@example.com", "", signingIn = false))
        assertFalse(AuthForm.isSubmitEnabled("rakesh@example.com", "secret", signingIn = true))
    }

    // --- Forgot password ------------------------------------------------------

    @Test fun forgotPasswordNeedsAValidEmailFirst() {
        assertEquals(
            "Enter your email above, then tap Forgot password.",
            AuthForm.forgotPasswordError(""),
        )
        assertEquals("Enter a valid email address.", AuthForm.forgotPasswordError("nope"))
        assertNull(AuthForm.forgotPasswordError(" rakesh@example.com "))
    }

    // --- Copy / label mapping --------------------------------------------------

    @Test fun labelsFollowModeAndLoadingState() {
        assertEquals("Welcome back", AuthForm.title(AuthMode.SIGN_IN))
        assertEquals("Create your account", AuthForm.title(AuthMode.CREATE_ACCOUNT))
        assertEquals("Sign in", AuthForm.submitLabel(AuthMode.SIGN_IN, signingIn = false))
        assertEquals("Create account", AuthForm.submitLabel(AuthMode.CREATE_ACCOUNT, signingIn = false))
        assertEquals("Signing in…", AuthForm.submitLabel(AuthMode.SIGN_IN, signingIn = true))
        assertEquals("Creating account…", AuthForm.submitLabel(AuthMode.CREATE_ACCOUNT, signingIn = true))
        assertEquals("New here?", AuthForm.togglePrompt(AuthMode.SIGN_IN))
        assertEquals("Create account", AuthForm.toggleAction(AuthMode.SIGN_IN))
        assertEquals("Already have an account?", AuthForm.togglePrompt(AuthMode.CREATE_ACCOUNT))
        assertEquals("Sign in", AuthForm.toggleAction(AuthMode.CREATE_ACCOUNT))
    }

    // --- Error / notice text mapping -------------------------------------------

    @Test fun displayMessageHidesBlankAndPassesFriendlyTextThrough() {
        assertNull(AuthForm.displayMessage(""))
        assertNull(AuthForm.displayMessage("   "))
        assertEquals(
            "Email or password is incorrect.",
            AuthForm.displayMessage("  Email or password is incorrect.  "),
        )
        assertEquals(
            "Couldn't connect. Check your internet connection.",
            AuthForm.displayMessage("Couldn't connect.\nCheck   your internet connection."),
        )
    }

    @Test fun displayMessageMapsRawFirebaseCodes() {
        assertEquals(
            "An account with this email already exists. Sign in instead.",
            AuthForm.displayMessage("EMAIL_EXISTS"),
        )
        assertEquals(
            "Email or password is incorrect.",
            AuthForm.displayMessage("INVALID_LOGIN_CREDENTIALS"),
        )
        assertEquals(
            "Choose a stronger password with at least 6 characters.",
            AuthForm.displayMessage("WEAK_PASSWORD : Password should be at least 6 characters"),
        )
        assertEquals(
            "Too many attempts. Wait a little while and try again.",
            AuthForm.displayMessage("too_many_attempts_try_later"),
        )
    }
}
