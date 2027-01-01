package com.soulcast.personalassistant

import android.Manifest
import android.accounts.AccountManager
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.print.PrintManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.UserRecoverableAuthException
import org.json.JSONObject
import java.util.ArrayDeque

/**
 * Shows the live Personal Assistant website (so page updates need no new APK) and adds what a
 * website can't do: the phone's own Google sign-in, exact alarms, and printing to PDF.
 */
class MainActivity : ComponentActivity() {
    companion object {
        const val APP_URL = "https://midhunvijayvs.github.io/personal-goal-tracker/"
        const val APP_HOST = "midhunvijayvs.github.io"
        const val APP_PATH = "/personal-goal-tracker"
    }

    lateinit var web: WebView
    /** True only while our own site is loaded, so no other page can use the bridge. */
    @Volatile var pageIsOurs = false

    private data class AuthJob(val id: String, val scopes: List<String>, var email: String)
    private val authQueue = ArrayDeque<AuthJob>()
    private var authJob: AuthJob? = null

    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val pickAccount = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val job = authJob ?: return@registerForActivityResult
        val name = res.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        if (name.isNullOrBlank()) finishAuth(job, null, "cancelled")
        else { job.email = name; fetchToken(job) }
    }
    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val job = authJob ?: return@registerForActivityResult
        if (res.resultCode == RESULT_OK) fetchToken(job, allowConsent = false)
        else finishAuth(job, null, "cancelled")
    }
    private val fileChooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data))
        fileCallback = null
    }
    val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notifier.createChannels(this)

        web = WebView(this)
        setContentView(web)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = "$userAgentString PersonalAssistantAndroid"
        }
        web.addJavascriptInterface(Bridge(this), "AndroidBridge")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (isOurs(u)) return false
                // Anything else (Google Calendar links etc.) opens outside the app.
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: Exception) { }
                return true
            }
            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                pageIsOurs = isOurs(Uri.parse(url))
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                return try { fileChooser.launch(params.createIntent()); true }
                catch (e: Exception) { fileCallback = null; false }
            }
        }
        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl(APP_URL)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        // Ask once for notifications (needed to show the alarm on Android 13+).
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !Prefs.get(this).getBoolean(Prefs.KEY_ASKED_NOTIF, false)) {
            Prefs.get(this).edit().putBoolean(Prefs.KEY_ASKED_NOTIF, true).apply()
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        SyncWorker.schedule(this)
        Thread { AlarmScheduler.rescheduleAll(this) }.start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    private fun isOurs(u: Uri) = u.scheme == "https" && u.host == APP_HOST && (u.path ?: "").startsWith(APP_PATH)

    // ---------- Google sign-in for the page ----------
    fun requestAuth(id: String, scope: String, hint: String) = runOnUiThread {
        authQueue.add(AuthJob(id, scope.split(" ").filter { it.isNotBlank() }, hint))
        if (authJob == null) nextAuth()
    }

    private fun nextAuth() {
        val job = authQueue.poll() ?: return
        authJob = job
        if (job.email.isBlank()) {
            // Let the user pick any Google account on the phone (or add one).
            val intent = AccountManager.newChooseAccountIntent(null, null, arrayOf("com.google"), null, null, null, null)
            pickAccount.launch(intent)
        } else fetchToken(job)
    }

    private fun fetchToken(job: AuthJob, allowConsent: Boolean = true) {
        Thread {
            try {
                val token = GoogleAuth.getToken(this, job.email, job.scopes)
                runOnUiThread { finishAuth(job, token, null) }
            } catch (e: UserRecoverableAuthException) {
                val i = e.intent
                runOnUiThread {
                    if (allowConsent && i != null) consent.launch(i) else finishAuth(job, null, "consent")
                }
            } catch (e: Exception) {
                runOnUiThread { finishAuth(job, null, e.javaClass.simpleName + ": " + (e.message ?: "")) }
            }
        }.start()
    }

    private fun finishAuth(job: AuthJob, token: String?, error: String?) {
        val r = JSONObject()
        if (token != null) {
            r.put("ok", true).put("access_token", token).put("expires_in", 3000).put("email", job.email)
        } else {
            r.put("ok", false).put("error", error ?: "failed")
        }
        resolveJs(job.id, r.toString())
        authJob = null
        nextAuth()
    }

    fun resolveJs(id: String, json: String) = runOnUiThread {
        web.evaluateJavascript("window.__paNativeResolve && window.__paNativeResolve(${JSONObject.quote(id)}, ${JSONObject.quote(json)})", null)
    }

    fun printPage() = runOnUiThread {
        val pm = getSystemService(PRINT_SERVICE) as PrintManager
        pm.print("Personal Assistant report", web.createPrintDocumentAdapter("Personal Assistant report"), null)
    }
}
