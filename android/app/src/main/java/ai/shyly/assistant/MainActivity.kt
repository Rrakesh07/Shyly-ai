package ai.shyly.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModelProvider
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import ai.shyly.assistant.ui.brand.ShylyBrandLockup

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[ChatModel::class.java]
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                if (BuildConfig.CHAT_URL.isEmpty() || BuildConfig.FIREBASE_KEY.isEmpty()) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) { Text("SHYLY AI: gateway or Firebase configuration is missing.") }
                } else if (!model.signedIn) {
                    var email by rememberSaveable { mutableStateOf("") }
                    var password by remember { mutableStateOf("") }
                    var createAccount by rememberSaveable { mutableStateOf(false) }
                    Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShylyBrandLockup(showTagline = true, modifier = Modifier.padding(bottom = 12.dp))
                        Text(if (createAccount) "Create your SHYLY AI account" else "Sign in to SHYLY AI")
                        OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Email,
                                imeAction = androidx.compose.ui.text.input.ImeAction.Next,
                                capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                            ))
                        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                                imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                            ))
                        Button(enabled = !model.signingIn, onClick = {
                            if (createAccount) model.signUp(email, password) else model.signIn(email, password)
                            if (model.signingIn) password = ""
                        }) {
                            Text(when {
                                model.signingIn && createAccount -> "Creating account…"
                                model.signingIn -> "Signing in…"
                                createAccount -> "Create account"
                                else -> "Sign in"
                            })
                        }
                        if (model.loginError.isNotEmpty()) {
                            Text(model.loginError, color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(enabled = !model.signingIn, onClick = {
                            model.clearAuthError()
                            createAccount = !createAccount
                        }) {
                            Text(if (createAccount) "Already have an account? Sign in" else "New here? Create account")
                        }
                    }
                } else Column(Modifier.safeDrawingPadding()) {
                    TextButton(onClick = model::signOut) { Text("Sign out") }
                    ChatScreen(model.messages, true, model::send, model::stop, model::retry)
                }
            }
        }
    }
}

@Composable
internal fun ChatScreen(messages: List<Message>, enabled: Boolean, send: (String) -> Unit, stop: () -> Unit, retry: (() -> Unit)? = null) {
    var draft by rememberSaveable { mutableStateOf("") }
    val busy = messages.lastOrNull()?.status == Status.STREAMING
    val list = rememberLazyListState()
    LaunchedEffect(messages.size) { if (messages.isNotEmpty()) list.scrollToItem(0) }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ShylyBrandLockup(compact = true)
            Text(if (enabled) "Chat gateway" else "Chat is available in debug builds only.", style = MaterialTheme.typography.labelLarge)
            if (messages.isEmpty() && enabled) Text("Send a message to start a conversation.")
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = true,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                items(messages.asReversed()) { message ->
                    val user = message.role == "user"
                    Surface(color = if (user) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(if (user) "You" else "Shyly", style = MaterialTheme.typography.labelMedium)
                            if (message.content.isNotEmpty()) Text(message.content)
                            if (message.status == Status.STREAMING) Text("Replying…", style = MaterialTheme.typography.labelSmall)
                            if (message.status == Status.INTERRUPTED) Text(listOf("Interrupted", message.note).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(draft, { draft = it }, Modifier.weight(1f).testTag("draft"), enabled = enabled,
                    label = { Text("Message") }, maxLines = 4)
                if (!busy && enabled && draft.isBlank() && messages.lastOrNull()?.status == Status.INTERRUPTED && retry != null) {
                    TextButton(onClick = retry) { Text("Retry") }
                }
                if (busy) Button(onClick = stop) { Text("Stop") }
                else Button(enabled = enabled && draft.isNotBlank(), onClick = { send(draft); draft = "" }) { Text("Send") }
            }
        }
    }
}
