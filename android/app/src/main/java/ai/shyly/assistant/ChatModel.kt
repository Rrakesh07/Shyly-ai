package ai.shyly.assistant

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

class ChatModel(app: Application) : AndroidViewModel(app) {
    private var prefs = app.getSharedPreferences("chat", 0)
    private var token = ""
    var signedIn by mutableStateOf(false); private set
    var signingIn by mutableStateOf(false); private set
    var loginError by mutableStateOf(""); private set
    private var loginCall: Call? = null
    private val main = Handler(Looper.getMainLooper())
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
        .followSslRedirects(false).retryOnConnectionFailure(false).readTimeout(120, TimeUnit.SECONDS).build()
    private var active: Call? = null
    var messages by mutableStateOf(emptyList<Message>())
        private set

    private fun update(next: List<Message>) {
        messages = next
        prefs.edit().putString("history", Transcript.save(next)).apply()
    }

    fun signIn(email: String, password: String) {
        if (signingIn || BuildConfig.FIREBASE_KEY.isEmpty()) return
        val body = org.json.JSONObject().put("email", email.trim()).put("password", password)
            .put("returnSecureToken", true).toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${BuildConfig.FIREBASE_KEY}").post(body).build()
        val call = client.newCall(request)
        loginCall = call; signingIn = true; loginError = ""
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = result(null, null)
            override fun onResponse(call: Call, response: Response) {
                val json = runCatching { response.use { if (it.isSuccessful) org.json.JSONObject(it.body!!.string()) else null } }.getOrNull()
                result(json?.optString("idToken"), json?.optString("localId"))
            }
            private fun result(id: String?, uid: String?) {
                main.post {
                    if (loginCall !== call) return@post
                    loginCall = null; signingIn = false
                    if (id.isNullOrBlank() || uid.isNullOrBlank()) { loginError = "Sign-in failed. Check your credentials and connection."; return@post }
                    val slot = java.security.MessageDigest.getInstance("SHA-256").digest(uid.toByteArray()).joinToString("") { "%02x".format(it) }
                    prefs = getApplication<Application>().getSharedPreferences("chat_$slot", 0)
                    messages = Transcript.restore(prefs.getString("history", "[]") ?: "[]")
                    token = id; signedIn = true
                }
            }
        })
    }
    fun signOut() { stop(); token = ""; signedIn = false; messages = emptyList() }
    fun send(text: String) {
        if (text.isBlank()) return
        requestReply(messages + Message("user", text.trim()))
    }

    fun retry() {
        val failed = messages.lastOrNull() ?: return
        if (failed.status == Status.INTERRUPTED && messages.getOrNull(messages.lastIndex - 1)?.role == "user") {
            requestReply(messages.dropLast(1))
        }
    }

    private fun requestReply(history: List<Message>) {
        if (!signedIn || active != null || BuildConfig.CHAT_URL.isEmpty()) return
        val body = Transcript.request(history).toRequestBody("application/json; charset=utf-8".toMediaType())
        val call = client.newCall(Request.Builder().url(BuildConfig.CHAT_URL).post(body)
            .header("Authorization", "Bearer $token").header("Accept", "application/x-ndjson").build())
        active = call
        update(history + Message("assistant", "", Status.STREAMING))
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = finish(call, e.message ?: "Connection failed")
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (it.code == 401) { main.post { if (active === call) { signOut(); loginError = "Session expired. Sign in again." } }; return }
                        if (!it.isSuccessful) throw IOException("Gateway returned HTTP ${it.code}")
                        val source = it.body?.source() ?: throw IOException("Empty response")
                        readStream(source) { chunk -> main.post {
                            if (active === call) replaceLast(messages.last().copy(content = messages.last().content + chunk))
                        } }
                    }
                    finish(call, null)
                } catch (e: Exception) {
                    finish(call, e.message ?: "Invalid gateway response")
                }
            }
        })
    }

    private fun replaceLast(m: Message) = update(messages.dropLast(1) + m)
    private fun finish(call: Call, error: String?) {
        main.post {
            if (active === call) {
                active = null
                replaceLast(messages.last().copy(status = if (error == null) Status.COMPLETE else Status.INTERRUPTED, note = error.orEmpty()))
            }
        }
    }
    fun stop() {
        val call = active ?: return
        active = null
        call.cancel()
        replaceLast(messages.last().copy(status = Status.INTERRUPTED))
    }
    override fun onCleared() { loginCall?.cancel(); loginCall = null; stop(); super.onCleared() }
}
