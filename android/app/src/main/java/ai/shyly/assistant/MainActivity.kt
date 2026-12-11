package ai.shyly.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import ai.shyly.assistant.data.preferences.ShylyThemeMode
import ai.shyly.assistant.data.preferences.ThemeViewModel
import ai.shyly.assistant.ui.brand.ShylyBrandLockup
import ai.shyly.assistant.ui.components.GlassPanel
import ai.shyly.assistant.ui.components.ShylyBackdrop
import ai.shyly.assistant.ui.settings.AppearanceDialog
import ai.shyly.assistant.ui.theme.ShylyTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[ChatModel::class.java]
        val themeModel = ViewModelProvider(this)[ThemeViewModel::class.java]
        setContent {
            val themeMode by themeModel.themeMode.collectAsState()
            ShylyTheme(themeMode) {
                ShylyBackdrop {
                    if (BuildConfig.CHAT_URL.isEmpty() || BuildConfig.FIREBASE_KEY.isEmpty()) {
                        ConfigurationNotice()
                    } else if (!model.signedIn) {
                        AuthenticationScreen(
                            model = model,
                            themeMode = themeMode,
                            onThemeModeSelected = themeModel::setThemeMode,
                        )
                    } else {
                        ChatScreen(
                            messages = model.messages,
                            enabled = true,
                            send = model::send,
                            stop = model::stop,
                            retry = model::retry,
                            onSignOut = model::signOut,
                            themeMode = themeMode,
                            onThemeModeSelected = themeModel::setThemeMode,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigurationNotice() {
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center) {
        GlassPanel(Modifier.fillMaxWidth()) {
            ShylyBrandLockup(showTagline = true)
            Spacer(Modifier.height(20.dp))
            Text("Configuration required", style = MaterialTheme.typography.titleLarge)
            Text("The AI gateway or Firebase configuration is missing.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ScreenHeader(
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
    signedIn: Boolean,
    onSignOut: () -> Unit = {},
) {
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShylyBrandLockup(compact = true)
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { showAppearance = true }) {
                Text("Appearance", style = MaterialTheme.typography.labelLarge)
            }
            if (signedIn) TextButton(onClick = onSignOut) { Text("Sign out") }
        }
    }
    if (showAppearance) {
        AppearanceDialog(
            selectedMode = themeMode,
            onModeSelected = onThemeModeSelected,
            onDismiss = { showAppearance = false },
        )
    }
}

@Composable
private fun AuthenticationScreen(
    model: ChatModel,
    themeMode: ShylyThemeMode,
    onThemeModeSelected: (ShylyThemeMode) -> Unit,
) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var createAccount by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val panelWidth = minOf(maxWidth - 36.dp, 520.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScreenHeader(themeMode, onThemeModeSelected, signedIn = false)
            Spacer(Modifier.height(18.dp))
            ShylyBrandLockup(showTagline = true)
            Spacer(Modifier.height(28.dp))
            GlassPanel(
                Modifier.width(panelWidth).animateContentSize(),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 26.dp),
            ) {
                Text(
                    if (createAccount) "Create your account" else "Welcome back",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (createAccount) "A thoughtful assistant, ready when you are." else "Sign in to continue with SHYLY AI.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(22.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    modifier = Modifier.fillMaxWidth().testTag("email"),
                    label = { Text("Email") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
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
                    modifier = Modifier.fillMaxWidth().testTag("password"),
                    label = { Text("Password") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                AnimatedVisibility(model.loginError.isNotEmpty()) {
                    Text(
                        model.loginError,
                        Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    enabled = !model.signingIn,
                    onClick = {
                        if (createAccount) model.signUp(email, password) else model.signIn(email, password)
                        if (model.signingIn) password = ""
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = MaterialTheme.shapes.medium,
                ) {
                    if (model.signingIn) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(when {
                        model.signingIn && createAccount -> "Creating account…"
                        model.signingIn -> "Signing in…"
                        createAccount -> "Create account"
                        else -> "Sign in"
                    })
                }
                TextButton(
                    enabled = !model.signingIn,
                    onClick = {
                        model.clearAuthError()
                        createAccount = !createAccount
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                ) {
                    Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                }
            }
        }
    }
}

@Composable
internal fun ChatScreen(
    messages: List<Message>,
    enabled: Boolean,
    send: (String) -> Unit,
    stop: () -> Unit,
    retry: (() -> Unit)? = null,
    onSignOut: () -> Unit = {},
    themeMode: ShylyThemeMode = ShylyThemeMode.SYSTEM,
    onThemeModeSelected: (ShylyThemeMode) -> Unit = {},
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val busy = messages.lastOrNull()?.status == Status.STREAMING
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.scrollToItem(0) }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
        ScreenHeader(themeMode, onThemeModeSelected, signedIn = true, onSignOut = onSignOut)
        GlassPanel(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your space", style = MaterialTheme.typography.titleLarge)
                    Text("A private conversation with SHYLY AI", color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                if (busy) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Thinking", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (!enabled) Text("Chat is available in debug builds only.", style = MaterialTheme.typography.labelLarge)
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                state = list,
                reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
            ) {
                if (messages.isEmpty() && enabled) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            ShylyBrandLockup(compact = false)
                            Spacer(Modifier.height(12.dp))
                            Text("What would you like to explore?", style = MaterialTheme.typography.titleMedium)
                            Text("Ask anything to begin.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(messages.asReversed()) { message ->
                    val user = message.role == "user"
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        color = if (user) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(if (user) "You" else "Shyly", style = MaterialTheme.typography.labelLarge,
                                color = if (user) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.tertiary)
                            if (message.content.isNotEmpty()) Text(message.content, Modifier.padding(top = 4.dp))
                            if (message.status == Status.STREAMING) Text("Replying…", Modifier.padding(top = 5.dp),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (message.status == Status.INTERRUPTED) Text(
                                listOf("Interrupted", message.note).filter { it.isNotBlank() }.joinToString(" · "),
                                Modifier.padding(top = 5.dp), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f).testTag("draft"),
                    enabled = enabled,
                    label = { Text("Message") },
                    maxLines = 4,
                    shape = MaterialTheme.shapes.medium,
                )
                if (!busy && enabled && draft.isBlank() && messages.lastOrNull()?.status == Status.INTERRUPTED && retry != null) {
                    TextButton(onClick = retry) { Text("Retry") }
                }
                if (busy) Button(onClick = stop, shape = MaterialTheme.shapes.medium) { Text("Stop") }
                else Button(
                    enabled = enabled && draft.isNotBlank(),
                    onClick = { send(draft); draft = "" },
                    shape = MaterialTheme.shapes.medium,
                ) { Text("Send") }
            }
        }
    }
}
