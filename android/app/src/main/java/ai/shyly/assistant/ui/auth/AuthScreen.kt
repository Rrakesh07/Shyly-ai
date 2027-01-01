package ai.shyly.assistant.ui.auth

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.shyly.assistant.SocialAuthPolicy
import ai.shyly.assistant.SocialProvider
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.ui.brand.ShylyBrandLockup
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.brand.ShylyLogo
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.ui.theme.ShylyTheme

/**
 * Everything the auth screen renders, with no ViewModel attached so the
 * screen can be previewed and tested as-is. [MainActivity] adapts
 * `ChatModel` into this state plus the callbacks below.
 */
internal data class AuthUiState(
    val signingIn: Boolean = false,
    val loginError: String = "",
    val authNotice: String = "",
    val themeMode: ShylyThemeMode = ShylyThemeMode.SYSTEM,
)

/**
 * Premium sign-in / create-account screen: orb hero, SHYLY wordmark and a
 * glass card over the ambient backdrop.
 *
 * [onSubmit] receives the trimmed email, the password and whether this is a
 * create-account attempt, and returns true when the request actually
 * started — only then is the password field cleared, matching the previous
 * behaviour where a rejected-by-validation attempt kept the typed password.
 * The password itself lives in plain `remember`, never `rememberSaveable`,
 * so it is never written to saved instance state.
 */
@Composable
internal fun AuthScreen(
    state: AuthUiState,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    onSubmit: (email: String, password: String, createAccount: Boolean) -> Boolean,
    onForgotPassword: (email: String) -> Unit,
    onModeChanged: () -> Unit,
    onSocial: (SocialProvider) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var email by rememberSaveable { mutableStateOf("") }
    // Plain remember: the password must not be written to saved instance
    // state, where it could survive process death.
    var password by remember { mutableStateOf("") }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    var setupProvider by remember { mutableStateOf<SocialProvider?>(null) }
    // Field errors appear once the user has had a fair chance: after a
    // submit/forgot attempt, or after leaving a field they filled in.
    var attempted by remember { mutableStateOf(false) }
    var forgotAttempted by remember { mutableStateOf(false) }
    var emailTouched by remember { mutableStateOf(false) }
    var passwordTouched by remember { mutableStateOf(false) }
    var emailFocused by remember { mutableStateOf(false) }
    var passwordFocused by remember { mutableStateOf(false) }

    val mode = if (createAccount) AuthMode.CREATE_ACCOUNT else AuthMode.SIGN_IN
    val errors = AuthForm.validate(email, password, mode)
    val showEmailError = errors.emailError != null &&
        (attempted || forgotAttempted || (emailTouched && email.isNotEmpty()))
    val showPasswordError = errors.passwordError != null &&
        (attempted || (passwordTouched && password.isNotEmpty()))
    val serverError = AuthForm.displayMessage(state.loginError)
    val notice = AuthForm.displayMessage(state.authNotice)

    fun attemptSubmit() {
        if (state.signingIn) return
        attempted = true
        if (!errors.isValid) return
        val started = onSubmit(AuthForm.normalizeEmail(email), password, createAccount)
        if (started) {
            password = ""
            passwordVisible = false
            attempted = false
            passwordTouched = false
        }
    }

    // Gentle one-shot entry: fade with a small rise, nothing bouncy.
    // Previews/screenshot tests start already-entered so they never capture
    // a blank, half-faded screen.
    val inspectionMode = LocalInspectionMode.current
    var entered by remember { mutableStateOf(inspectionMode) }
    LaunchedEffect(Unit) { entered = true }
    val entry by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(durationMillis = 480),
        label = "auth entry",
    )

    BoxWithConstraints(
        modifier.fillMaxSize().safeDrawingPadding().imePadding(),
    ) {
        val compactHeight = maxHeight < 700.dp
        val panelWidth = minOf(maxWidth - 40.dp, 480.dp)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .graphicsLayer(alpha = entry, translationY = (1f - entry) * 28f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.width(panelWidth)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    AppearancePill(onClick = { showAppearance = true })
                }
                Spacer(Modifier.height(if (compactHeight) 0.dp else 4.dp))

                // Hero: the living orb over the wordmark. It smiles once the
                // form is ready to go (or a reset email is on its way).
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    ShylyLogo(modifier = Modifier.size(if (compactHeight) 72.dp else 92.dp))
                    ShylyWordmark()
                    if (!compactHeight) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "INTELLIGENCE, IN FLOW",
                            style = MaterialTheme.typography.labelSmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                letterSpacing = 2.2.sp,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(if (compactHeight) 10.dp else 16.dp))

                GlassPanel(
                    Modifier.fillMaxWidth().animateContentSize(),
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 20.dp),
                ) {
                    Text(
                        AuthForm.title(mode),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        AuthForm.subtitle(mode),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(16.dp))

                    SocialButtons(enabled = !state.signingIn) { provider ->
                        if (SocialAuthPolicy.isConfigured(provider)) onSocial(provider)
                        else setupProvider = provider
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                        Text(
                            "  or continue with email  ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(Modifier.weight(1f).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    }
                    Spacer(Modifier.height(12.dp))

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("email")
                            .onFocusChanged { focus ->
                                if (emailFocused && !focus.isFocused) emailTouched = true
                                emailFocused = focus.isFocused
                            },
                        label = { Text("Email") },
                        placeholder = { Text("you@example.com") },
                        leadingIcon = {
                            AuthGlyph(
                                kind = GlyphKind.MAIL,
                                active = emailFocused,
                                modifier = Modifier.size(22.dp),
                            )
                        },
                        singleLine = true,
                        enabled = !state.signingIn,
                        isError = showEmailError,
                        supportingText = if (showEmailError) {
                            { Text(errors.emailError.orEmpty()) }
                        } else {
                            null
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = authFieldColors(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next,
                            capitalization = KeyboardCapitalization.None,
                            autoCorrectEnabled = false,
                        ),
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("password")
                            .onFocusChanged { focus ->
                                if (passwordFocused && !focus.isFocused) passwordTouched = true
                                passwordFocused = focus.isFocused
                            },
                        label = { Text("Password") },
                        placeholder = { Text("Your password") },
                        leadingIcon = {
                            AuthGlyph(
                                kind = GlyphKind.LOCK,
                                active = passwordFocused,
                                modifier = Modifier.size(22.dp),
                            )
                        },
                        trailingIcon = {
                            PasswordVisibilityToggle(
                                visible = passwordVisible,
                                enabled = !state.signingIn,
                                onToggle = { passwordVisible = !passwordVisible },
                            )
                        },
                        singleLine = true,
                        enabled = !state.signingIn,
                        isError = showPasswordError,
                        supportingText = when {
                            showPasswordError -> ({ Text(errors.passwordError.orEmpty()) })
                            createAccount -> ({
                                Text("At least ${AuthForm.MIN_PASSWORD_LENGTH} characters.")
                            })
                            else -> null
                        },
                        shape = RoundedCornerShape(16.dp),
                        colors = authFieldColors(),
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { attemptSubmit() }),
                    )

                    if (!createAccount) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(
                                enabled = !state.signingIn,
                                onClick = {
                                    // Validate here so a blank/invalid email
                                    // points at the field instead of sending
                                    // a doomed reset request.
                                    if (AuthForm.forgotPasswordError(email) != null) {
                                        forgotAttempted = true
                                    } else {
                                        onForgotPassword(AuthForm.normalizeEmail(email))
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Forgot password?")
                            }
                        }
                    } else {
                        Spacer(Modifier.height(14.dp))
                    }

                    AnimatedVisibility(notice != null) {
                        AuthMessage(text = notice.orEmpty(), isError = false)
                    }
                    AnimatedVisibility(serverError != null) {
                        AuthMessage(text = serverError.orEmpty(), isError = true)
                    }
                    if (notice != null || serverError != null) Spacer(Modifier.height(14.dp))

                    GradientSubmitButton(
                        label = AuthForm.submitLabel(mode, state.signingIn),
                        loading = state.signingIn,
                        enabled = AuthForm.isSubmitEnabled(email, password, state.signingIn),
                        onClick = ::attemptSubmit,
                    )

                    Spacer(Modifier.height(10.dp))
                    TextButton(
                        enabled = !state.signingIn,
                        onClick = {
                            onModeChanged()
                            createAccount = !createAccount
                            attempted = false
                            forgotAttempted = false
                            emailTouched = false
                            passwordTouched = false
                            passwordVisible = false
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(
                            buildAnnotatedString {
                                withStyle(
                                    SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant),
                                ) { append(AuthForm.togglePrompt(mode) + " ") }
                                withStyle(
                                    SpanStyle(
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                ) { append(AuthForm.toggleAction(mode)) }
                            },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Text(
                    "SHYLY never stores your password.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (showAppearance) {
        AppearanceDialog(state.themeMode, onThemeModeSelected) { showAppearance = false }
    }
    setupProvider?.let { provider ->
        SocialSetupSheet(provider) { setupProvider = null }
    }
}

/**
 * Shown when the gateway/Firebase configuration is missing from the build:
 * a calm explanation instead of a sign-in form that cannot work.
 */
@Composable
internal fun ConfigurationNotice(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
        val panelWidth = minOf(maxWidth, 480.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            ShylyLogo(modifier = Modifier.size(104.dp))
            Spacer(Modifier.height(8.dp))
            ShylyBrandLockup(showTagline = true)
            Spacer(Modifier.height(26.dp))
            GlassPanel(
                Modifier.width(panelWidth),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 26.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AuthGlyph(
                            kind = GlyphKind.WARNING,
                            active = true,
                            modifier = Modifier.size(24.dp),
                            activeColor = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "Configuration required",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.semantics { heading() },
                    )
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "The AI gateway or Firebase configuration is missing from this build, " +
                        "so sign-in can't start yet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Please install an updated build of SHYLY AI, or contact support if " +
                        "this keeps happening.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun ShylyWordmark() {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "SHYLY",
            style = MaterialTheme.typography.headlineMedium.copy(
                color = colors.onSurface,
                fontWeight = FontWeight.Bold,
                letterSpacing = 5.sp,
            ),
        )
        Text(
            " AI",
            style = MaterialTheme.typography.headlineMedium.copy(
                brush = Brush.linearGradient(
                    listOf(colors.tertiary, colors.primary, colors.secondary),
                ),
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
            ),
        )
    }
}

@Composable
private fun AppearancePill(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(colors.surface.copy(alpha = 0.55f))
            .border(1.dp, colors.outlineVariant.copy(alpha = 0.8f), CircleShape),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        AuthGlyph(kind = GlyphKind.APPEARANCE, active = true, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Appearance", color = colors.onSurface, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun authFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.45f),
    disabledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.30f),
    errorContainerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.28f),
)

@Composable
private fun GradientSubmitButton(
    label: String,
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    // Deep brand gradient (cyan -> blue -> violet) chosen so white text keeps
    // its contrast in both themes, unlike the paler dark-theme primary.
    val gradient = Brush.horizontalGradient(
        listOf(Color(0xFF0B7EA4), Color(0xFF3D5BFF), Color(0xFF7C3AED)),
    )
    val shape = RoundedCornerShape(18.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color.White.copy(alpha = 0.85f),
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(gradient)
            .graphicsLayer(alpha = if (enabled || loading) 1f else 0.45f),
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(19.dp),
                color = Color.White,
                strokeWidth = 2.2.dp,
            )
            Spacer(Modifier.width(12.dp))
        }
        Text(label, style = MaterialTheme.typography.titleSmall.copy(color = Color.White))
    }
}

/** One compact premium note — neutral glass, never a brown/red block. */
@Composable
private fun AuthMessage(text: String, isError: Boolean) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant.copy(alpha = 0.45f))
            .border(1.dp, colors.outlineVariant.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AuthGlyph(
            kind = if (isError) GlyphKind.WARNING else GlyphKind.INFO,
            active = true,
            modifier = Modifier.size(18.dp),
            activeColor = if (isError) colors.error else colors.primary,
        )
        Spacer(Modifier.width(10.dp))
        Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SocialSetupSheet(provider: SocialProvider, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SocialGlyph(provider, Modifier.size(44.dp))
            Spacer(Modifier.height(14.dp))
            Text(
                "${provider.label} sign-in needs setup",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "It is built into Shyly. Switch it on once:",
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(18.dp))
            SocialAuthPolicy.setupSteps(provider).forEachIndexed { index, step ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                    Box(
                        Modifier.size(26.dp).clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${index + 1}", color = colors.primary, style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(step, color = colors.onSurface, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(20.dp))
            GradientSubmitButton(label = "Use email instead", loading = false, enabled = true, onClick = onDismiss)
        }
    }
}

@Composable
private fun PasswordVisibilityToggle(
    visible: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    // A plain 48dp TextButton-free target: IconButton is avoided only to keep
    // the drawn eye glyph; semantics come from the button itself.
    IconButton(
        onClick = onToggle,
        enabled = enabled,
        modifier = Modifier.size(48.dp),
    ) {
        AuthGlyph(
            kind = if (visible) GlyphKind.EYE_OFF else GlyphKind.EYE,
            active = visible,
            modifier = Modifier
                .size(23.dp)
                .semantics {
                    contentDescription = if (visible) "Hide password" else "Show password"
                },
        )
    }
}

// --- Hand-drawn glyphs -------------------------------------------------------
// The project has no material-icons dependency (checked in build.gradle.kts),
// so the few icons this screen needs are simple Canvas strokes in the same
// line style: rounded caps, one weight, tinted by focus/state.

private enum class GlyphKind { MAIL, LOCK, EYE, EYE_OFF, APPEARANCE, WARNING, INFO }

@Composable
private fun AuthGlyph(
    kind: GlyphKind,
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
) {
    val tint by animateColorAsState(
        targetValue = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(durationMillis = 180),
        label = "auth glyph tint",
    )
    Canvas(modifier) {
        val stroke = size.minDimension * 0.085f
        when (kind) {
            GlyphKind.MAIL -> drawMail(tint, stroke)
            GlyphKind.LOCK -> drawLock(tint, stroke)
            GlyphKind.EYE -> drawEye(tint, stroke, crossed = false)
            GlyphKind.EYE_OFF -> drawEye(tint, stroke, crossed = true)
            GlyphKind.APPEARANCE -> drawAppearance(tint, stroke)
            GlyphKind.WARNING -> drawWarning(tint, stroke)
            GlyphKind.INFO -> drawInfo(tint, stroke)
        }
    }
}

private fun DrawScope.glyphStroke(width: Float) = Stroke(
    width = width,
    cap = StrokeCap.Round,
    join = StrokeJoin.Round,
)

private fun DrawScope.drawMail(color: Color, strokeWidth: Float) {
    val w = size.width
    val h = size.height
    val left = w * 0.08f
    val top = h * 0.22f
    val boxW = w * 0.84f
    val boxH = h * 0.56f
    drawRoundRect(
        color = color,
        topLeft = Offset(left, top),
        size = Size(boxW, boxH),
        cornerRadius = CornerRadius(w * 0.10f),
        style = glyphStroke(strokeWidth),
    )
    val flap = Path().apply {
        moveTo(left + w * 0.04f, top + h * 0.06f)
        lineTo(w * 0.50f, top + boxH * 0.58f)
        lineTo(left + boxW - w * 0.04f, top + h * 0.06f)
    }
    drawPath(flap, color, style = glyphStroke(strokeWidth))
}

private fun DrawScope.drawLock(color: Color, strokeWidth: Float) {
    val w = size.width
    val h = size.height
    // Shackle.
    drawArc(
        color = color,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(w * 0.28f, h * 0.10f),
        size = Size(w * 0.44f, h * 0.44f),
        style = glyphStroke(strokeWidth),
    )
    drawLine(color, Offset(w * 0.28f, h * 0.32f), Offset(w * 0.28f, h * 0.46f), strokeWidth, StrokeCap.Round)
    drawLine(color, Offset(w * 0.72f, h * 0.32f), Offset(w * 0.72f, h * 0.46f), strokeWidth, StrokeCap.Round)
    // Body.
    drawRoundRect(
        color = color,
        topLeft = Offset(w * 0.16f, h * 0.44f),
        size = Size(w * 0.68f, h * 0.46f),
        cornerRadius = CornerRadius(w * 0.12f),
        style = glyphStroke(strokeWidth),
    )
    drawCircle(color, radius = w * 0.055f, center = Offset(w * 0.50f, h * 0.67f))
}

private fun DrawScope.drawEye(color: Color, strokeWidth: Float, crossed: Boolean) {
    val w = size.width
    val h = size.height
    val outline = Path().apply {
        moveTo(w * 0.06f, h * 0.50f)
        quadraticBezierTo(w * 0.50f, h * 0.08f, w * 0.94f, h * 0.50f)
        quadraticBezierTo(w * 0.50f, h * 0.92f, w * 0.06f, h * 0.50f)
        close()
    }
    drawPath(outline, color, style = glyphStroke(strokeWidth))
    drawCircle(
        color = color,
        radius = w * 0.14f,
        center = center,
        style = glyphStroke(strokeWidth),
    )
    if (crossed) {
        drawLine(
            color,
            Offset(w * 0.14f, h * 0.86f),
            Offset(w * 0.86f, h * 0.14f),
            strokeWidth,
            StrokeCap.Round,
        )
    }
}

private fun DrawScope.drawAppearance(color: Color, strokeWidth: Float) {
    val radius = size.minDimension * 0.40f
    drawCircle(color, radius = radius, center = center, style = glyphStroke(strokeWidth))
    // Filled left half: the classic light/dark contrast mark.
    drawArc(
        color = color,
        startAngle = 90f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(center.x - radius, center.y - radius),
        size = Size(radius * 2f, radius * 2f),
    )
}

private fun DrawScope.drawWarning(color: Color, strokeWidth: Float) {
    val w = size.width
    val h = size.height
    val triangle = Path().apply {
        moveTo(w * 0.50f, h * 0.12f)
        lineTo(w * 0.92f, h * 0.84f)
        lineTo(w * 0.08f, h * 0.84f)
        close()
    }
    drawPath(triangle, color, style = glyphStroke(strokeWidth))
    drawLine(color, Offset(w * 0.50f, h * 0.40f), Offset(w * 0.50f, h * 0.62f), strokeWidth, StrokeCap.Round)
    drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.50f, h * 0.73f))
}

private fun DrawScope.drawInfo(color: Color, strokeWidth: Float) {
    val radius = size.minDimension * 0.40f
    drawCircle(color, radius = radius, center = center, style = glyphStroke(strokeWidth))
    drawLine(
        color,
        Offset(center.x, size.height * 0.44f),
        Offset(center.x, size.height * 0.70f),
        strokeWidth,
        StrokeCap.Round,
    )
    drawCircle(color, radius = size.width * 0.045f, center = Offset(center.x, size.height * 0.31f))
}

// --- Previews ----------------------------------------------------------------
// Parameterised state only — no ViewModel — so these render in Android
// Studio and compile-check the light/dark layouts.

@Preview(name = "Auth · Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun AuthScreenLightPreview() {
    ShylyTheme(ShylyThemeMode.LIGHT) {
        ShylyBackdrop {
            AuthScreen(
                state = AuthUiState(themeMode = ShylyThemeMode.LIGHT),
                onThemeModeSelected = {},
                onSubmit = { _, _, _ -> false },
                onForgotPassword = {},
                onModeChanged = {},
            )
        }
    }
}

@Preview(
    name = "Auth · Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun AuthScreenDarkPreview() {
    ShylyTheme(ShylyThemeMode.DARK) {
        ShylyBackdrop {
            AuthScreen(
                state = AuthUiState(
                    loginError = "Email or password is incorrect.",
                    themeMode = ShylyThemeMode.DARK,
                ),
                onThemeModeSelected = {},
                onSubmit = { _, _, _ -> false },
                onForgotPassword = {},
                onModeChanged = {},
            )
        }
    }
}

@Preview(name = "Configuration · Light", showBackground = true, widthDp = 390, heightDp = 844)
@Composable
private fun ConfigurationNoticeLightPreview() {
    ShylyTheme(ShylyThemeMode.LIGHT) {
        ShylyBackdrop { ConfigurationNotice() }
    }
}

@Preview(
    name = "Configuration · Dark",
    showBackground = true,
    widthDp = 390,
    heightDp = 844,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ConfigurationNoticeDarkPreview() {
    ShylyTheme(ShylyThemeMode.DARK) {
        ShylyBackdrop { ConfigurationNotice() }
    }
}

/** Premium social sign-in row: Google, GitHub, Facebook. */
@Composable
private fun SocialButtons(enabled: Boolean, onSocial: (SocialProvider) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SocialButton(SocialProvider.GOOGLE, enabled, onSocial)
        SocialButton(SocialProvider.GITHUB, enabled, onSocial)
        SocialButton(SocialProvider.FACEBOOK, enabled, onSocial)
    }
}

@Composable
private fun SocialButton(provider: SocialProvider, enabled: Boolean, onSocial: (SocialProvider) -> Unit) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.material3.OutlinedButton(
        onClick = { onSocial(provider) },
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).testTag("social-${provider.name.lowercase()}"),
        shape = RoundedCornerShape(16.dp),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = colors.surface.copy(alpha = 0.55f),
            contentColor = colors.onSurface,
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant),
    ) {
        SocialGlyph(provider, Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text("Continue with ${provider.label}", style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * Accurate brand marks for the sign-in buttons, drawn from the providers'
 * standard 24dp / 16dp vector geometry (nominative use on auth buttons).
 */
@Composable
private fun SocialGlyph(provider: SocialProvider, modifier: Modifier = Modifier) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    Canvas(modifier) {
        val s = size.minDimension
        fun drawBrand(pathData: String, viewBox: Float, color: Color) {
            val path = PathParser().parsePathString(pathData).toPath()
            withTransform({
                translate((size.width - s) / 2f, (size.height - s) / 2f)
                scale(s / viewBox, s / viewBox, Offset.Zero)
            }) { drawPath(path, color) }
        }
        when (provider) {
            SocialProvider.GOOGLE -> {
                drawBrand(
                    "M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z",
                    24f, Color(0xFF4285F4),
                )
                drawBrand(
                    "M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z",
                    24f, Color(0xFF34A853),
                )
                drawBrand(
                    "M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l2.85-2.22.81-.62z",
                    24f, Color(0xFFFBBC05),
                )
                drawBrand(
                    "M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z",
                    24f, Color(0xFFEA4335),
                )
            }
            SocialProvider.GITHUB -> drawBrand(
                "M8 0C3.58 0 0 3.58 0 8c0 3.54 2.29 6.53 5.47 7.59.4.07.55-.17.55-.38 0-.19-.01-.82-.01-1.49-2.01.37-2.53-.49-2.69-.94-.09-.23-.48-.94-.82-1.13-.28-.15-.68-.52-.01-.53.63-.01 1.08.58 1.23.82.72 1.21 1.87.87 2.33.66.07-.52.28-.87.51-1.07-1.78-.2-3.64-.89-3.64-3.95 0-.87.31-1.59.82-2.15-.08-.2-.36-1.02.08-2.12 0 0 .67-.21 2.2.82.64-.18 1.32-.27 2-.27.68 0 1.36.09 2 .27 1.53-1.04 2.2-.82 2.2-.82.44 1.1.16 1.92.08 2.12.51.56.82 1.27.82 2.15 0 3.07-1.87 3.75-3.65 3.95.29.25.54.73.54 1.48 0 1.07-.01 1.93-.01 2.2 0 .21.15.46.55.38A8.013 8.013 0 0 0 16 8c0-4.42-3.58-8-8-8Z",
                16f, onSurface,
            )
            SocialProvider.FACEBOOK -> {
                // White disc behind so the f cut-out reads white on any theme.
                drawCircle(Color.White, s * 0.5f, center)
                drawBrand(
                    "M24 12.073c0-6.627-5.373-12-12-12s-12 5.373-12 12c0 5.99 4.388 10.954 10.125 11.854v-8.385H7.078v-3.47h3.047V9.43c0-3.007 1.792-4.669 4.533-4.669 1.312 0 2.686.235 2.686.235v2.953H15.83c-1.491 0-1.956.925-1.956 1.874v2.25h3.328l-.532 3.47h-2.796v8.385C19.612 23.027 24 18.062 24 12.073z",
                    24f, Color(0xFF1877F2),
                )
            }
        }
    }
}
