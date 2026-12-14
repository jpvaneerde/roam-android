package cloud.jplay.roam.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.data.AuthInfo
import cloud.jplay.roam.data.Provider
import cloud.jplay.roam.ui.components.ErrorNotice
import cloud.jplay.roam.ui.components.Gap
import cloud.jplay.roam.ui.components.Logo
import cloud.jplay.roam.ui.components.PrimaryButton
import cloud.jplay.roam.ui.components.SoftButton
import cloud.jplay.roam.ui.theme.palette
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
private fun AuthFrame(content: @Composable () -> Unit) {
    val site = RoamApp.graph.session.state.collectAsState().value.site
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Logo(site.branding.prefix, site.branding.name, height = 44.dp, animated = true)
            if (site.branding.tagline.isNotEmpty()) Text(site.branding.tagline, color = palette.muted)
            Gap(12.dp)
            content()
        }
    }
}

/** First start: where does Roam live? */
@Composable
fun ServerScreen() {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(g.store.serverUrl.ifEmpty { "https://roam.jplay.cloud" }) }
    var busy by remember { mutableStateOf(false) }
    val error = g.session.state.collectAsState().value.error
    AuthFrame {
        Text("Which Roam server?", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            url, { url = it }, label = { Text("Server address") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        error?.let { ErrorNotice(it) }
        PrimaryButton(if (busy) "Connecting…" else "Connect", onClick = {
            busy = true
            scope.launch {
                g.session.setServer(url)
                busy = false
            }
        }, enabled = !busy && url.isNotBlank(), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun LoginScreen(onRegister: () -> Unit) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sso by remember { mutableStateOf<Provider?>(null) }
    val providers = g.session.value.providers

    if (sso != null) {
        SsoScreen(sso!!, invite = null, onDone = { sso = null }, onError = { error = it; sso = null })
        return
    }

    AuthFrame {
        OutlinedTextField(
            email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        (error ?: g.session.value.error)?.let { ErrorNotice(it) }
        PrimaryButton(if (busy) "Logging in…" else "Log in", onClick = {
            busy = true
            error = null
            scope.launch {
                try {
                    g.session.login(email.trim(), password)
                } catch (e: Exception) {
                    error = e.message
                }
                busy = false
            }
        }, enabled = !busy && email.isNotBlank() && password.isNotBlank(), modifier = Modifier.fillMaxWidth())
        for (p in providers) SoftButton("Continue with ${p.label}", onClick = { sso = p }, modifier = Modifier.fillMaxWidth())
        TextButton(onClick = onRegister) { Text("I have an invite", color = palette.accent2) }
        TextButton(onClick = { g.session.forgetServer() }) { Text("Change server", color = palette.muted) }
    }
}

@Composable
fun RegisterScreen(onBack: () -> Unit) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    var invite by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<AuthInfo?>(null) }
    var sso by remember { mutableStateOf<Provider?>(null) }
    BackHandler { onBack() }

    LaunchedEffect(invite) {
        info = if (invite.replace("-", "").length >= 12) runCatching { g.session.authInfo(invite) }.getOrNull() else null
        info?.invite?.email?.let { if (email.isEmpty()) email = it }
    }

    if (sso != null) {
        SsoScreen(sso!!, invite = invite, onDone = { sso = null }, onError = { error = it; sso = null })
        return
    }

    AuthFrame {
        Text("Join with an invite", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        OutlinedTextField(invite, { invite = it.uppercase() }, label = { Text("Invite code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        info?.invite?.let {
            if (it.valid) Text("Invited by ${it.from ?: "a friend"}", color = palette.accent2)
            else Text(it.message ?: "That code doesn't work.", color = palette.danger)
        }
        OutlinedTextField(name, { name = it }, label = { Text("Your name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            password, { password = it }, label = { Text("Password (10+ characters)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
        )
        error?.let { ErrorNotice(it) }
        PrimaryButton(if (busy) "Creating…" else "Create account", onClick = {
            busy = true
            error = null
            scope.launch {
                try {
                    g.session.register(email.trim(), name.trim(), password, invite.trim())
                } catch (e: Exception) {
                    error = e.message
                }
                busy = false
            }
        }, enabled = !busy && email.isNotBlank() && name.isNotBlank() && password.length >= 10, modifier = Modifier.fillMaxWidth())
        for (p in g.session.value.providers) SoftButton("Join with ${p.label}", onClick = { sso = p }, enabled = invite.isNotBlank(), modifier = Modifier.fillMaxWidth())
        TextButton(onClick = onBack) { Text("Back to log in", color = palette.muted) }
    }
}

/**
 * Single sign-on in a WebView: the server finishes the sign-in with a login cookie, which we copy
 * to our own HTTP client. (Google refuses sign-in inside embedded browsers; Microsoft and other
 * providers work.)
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SsoScreen(provider: Provider, invite: String?, onDone: () -> Unit, onError: (String) -> Unit) {
    val g = RoamApp.graph
    val scope = rememberCoroutineScope()
    val base = g.api.base
    val start = "$base/api/auth/oidc/${provider.id}/start" + if (!invite.isNullOrBlank()) "?invite=${java.net.URLEncoder.encode(invite, "UTF-8")}" else ""
    BackHandler { onDone() }
    AndroidView(modifier = Modifier.fillMaxSize().safeDrawingPadding(), factory = { ctx ->
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            CookieManager.getInstance().setAcceptCookie(true)
            webViewClient = object : WebViewClient() {
                private fun check(url: String): Boolean {
                    if (!url.startsWith(base)) return false
                    val path = url.removePrefix(base)
                    val uri = android.net.Uri.parse(url)
                    if (path.startsWith("/api/auth/oidc/")) return false
                    uri.getQueryParameter("error")?.let { onError(it); return true }
                    // Back at the app itself: the login cookie is set.
                    val cookies = CookieManager.getInstance().getCookie(base)
                    if (!cookies.isNullOrEmpty()) {
                        val httpUrl = base.toHttpUrlOrNull()
                        if (httpUrl != null) g.api.jar.addFromHeader(httpUrl, cookies)
                        scope.launch {
                            g.session.refresh()
                            onDone()
                        }
                        return true
                    }
                    return false
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = check(request.url.toString())
                override fun onPageFinished(view: WebView, url: String) {
                    check(url)
                }
            }
            loadUrl(start)
        }
    })
}
