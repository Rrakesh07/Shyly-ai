package ai.shyly.assistant.ui.auth

/**
 * Pure sign-in / create-account form logic: no Compose, no Android types, so
 * every rule the auth screen shows can be unit-tested on the JVM.
 *
 * The rules deliberately mirror what the backend already enforces
 * (`AuthValidation` in FirebaseAuthApi / Firebase itself) so the screen never
 * promises something the sign-in call will then reject:
 *  - the email must look like a real address (trimmed before checking),
 *  - a new account needs a password of at least [MIN_PASSWORD_LENGTH]
 *    characters (Firebase's minimum),
 *  - signing in only requires a non-empty password here; a wrong or legacy
 *    short password is reported by the backend, not pre-judged by the form.
 */
internal enum class AuthMode { SIGN_IN, CREATE_ACCOUNT }

/** Field-level errors for the current form contents; null means "fine". */
internal data class AuthFormErrors(
    val emailError: String? = null,
    val passwordError: String? = null,
) {
    val isValid: Boolean get() = emailError == null && passwordError == null
}

internal object AuthForm {
    /** Firebase's minimum password length for a new account. */
    const val MIN_PASSWORD_LENGTH = 6

    // One "@", no spaces, a dotted domain with a real-looking final label.
    // Label-level checks (empty labels, leading/trailing dots or hyphens,
    // doubled dots) are done in code below because a single regex that
    // covers them all stops being readable — and stops being correct.
    private val emailPattern = Regex(
        "^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$",
    )

    fun normalizeEmail(email: String): String = email.trim()

    fun isValidEmail(email: String): Boolean {
        val clean = normalizeEmail(email)
        if (clean.isEmpty() || clean.length > 254) return false
        if (!emailPattern.matches(clean)) return false
        val local = clean.substringBefore('@')
        val domain = clean.substringAfter('@')
        if (local.startsWith('.') || local.endsWith('.') || ".." in local) return false
        // Every domain label must be non-empty and must not start or end
        // with a hyphen ("a@-mail.com", "a@mail..com", "a@.com").
        return domain.split('.').all { label ->
            label.isNotEmpty() && !label.startsWith('-') && !label.endsWith('-')
        }
    }

    fun emailError(email: String): String? = when {
        normalizeEmail(email).isEmpty() -> "Enter your email address."
        !isValidEmail(email) -> "Enter a valid email address."
        else -> null
    }

    fun passwordError(password: String, mode: AuthMode): String? = when {
        password.isEmpty() -> "Enter your password."
        mode == AuthMode.CREATE_ACCOUNT && password.length < MIN_PASSWORD_LENGTH ->
            "Your password must be at least $MIN_PASSWORD_LENGTH characters."
        else -> null
    }

    fun validate(email: String, password: String, mode: AuthMode): AuthFormErrors =
        AuthFormErrors(
            emailError = emailError(email),
            passwordError = passwordError(password, mode),
        )

    fun isFormValid(email: String, password: String, mode: AuthMode): Boolean =
        validate(email, password, mode).isValid

    /**
     * Whether the primary button accepts taps. It stays enabled for a
     * filled-in but invalid form so tapping it can surface the field errors
     * (a disabled button gives a screen-reader user nothing to discover);
     * it only turns off while a request is running or the form is still
     * essentially empty.
     */
    fun isSubmitEnabled(email: String, password: String, signingIn: Boolean): Boolean =
        !signingIn && normalizeEmail(email).isNotEmpty() && password.isNotEmpty()

    /** Error to show instead of sending a reset email, or null to send it. */
    fun forgotPasswordError(email: String): String? = when {
        normalizeEmail(email).isEmpty() ->
            "Enter your email above, then tap Forgot password."
        !isValidEmail(email) -> "Enter a valid email address."
        else -> null
    }

    fun title(mode: AuthMode): String = when (mode) {
        AuthMode.SIGN_IN -> "Welcome back"
        AuthMode.CREATE_ACCOUNT -> "Create your account"
    }

    fun subtitle(mode: AuthMode): String = when (mode) {
        AuthMode.SIGN_IN -> "Sign in to continue with SHYLY AI."
        AuthMode.CREATE_ACCOUNT -> "A thoughtful assistant, ready when you are."
    }

    fun submitLabel(mode: AuthMode, signingIn: Boolean): String = when {
        signingIn && mode == AuthMode.CREATE_ACCOUNT -> "Creating account…"
        signingIn -> "Signing in…"
        mode == AuthMode.CREATE_ACCOUNT -> "Create account"
        else -> "Sign in"
    }

    /** The "switch mode" prompt: muted lead-in plus the emphasised action. */
    fun togglePrompt(mode: AuthMode): String = when (mode) {
        AuthMode.SIGN_IN -> "New here?"
        AuthMode.CREATE_ACCOUNT -> "Already have an account?"
    }

    fun toggleAction(mode: AuthMode): String = when (mode) {
        AuthMode.SIGN_IN -> "Create account"
        AuthMode.CREATE_ACCOUNT -> "Sign in"
    }

    /**
     * Compact text for the inline error/notice line. Backend messages are
     * already written for people, so they pass through trimmed; a raw
     * Firebase error code (should one ever leak through) is mapped to the
     * same friendly wording the auth API uses, and blank means "show
     * nothing" rather than an empty error box.
     */
    fun displayMessage(raw: String): String? {
        val clean = raw.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return null
        return when (clean.uppercase().substringBefore(':').trim()) {
            "EMAIL_EXISTS" -> "An account with this email already exists. Sign in instead."
            "INVALID_EMAIL" -> "Enter a valid email address."
            "WEAK_PASSWORD" ->
                "Choose a stronger password with at least $MIN_PASSWORD_LENGTH characters."
            "EMAIL_NOT_FOUND", "INVALID_PASSWORD", "INVALID_LOGIN_CREDENTIALS" ->
                "Email or password is incorrect."
            "USER_DISABLED" -> "This account has been disabled. Contact support for help."
            "TOO_MANY_ATTEMPTS_TRY_LATER" ->
                "Too many attempts. Wait a little while and try again."
            "OPERATION_NOT_ALLOWED" -> "Email and password accounts aren't enabled for this app."
            "API_KEY_INVALID", "INVALID_API_KEY" ->
                "Firebase Authentication isn't configured correctly."
            else -> clean
        }
    }
}
