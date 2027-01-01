package com.soulcast.personalassistant

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.GoogleAuthUtil

/**
 * Google access tokens from the accounts signed in on this phone (Settings > Accounts).
 * getToken blocks, so never call it on the main thread.
 */
object GoogleAuth {
    const val SCOPE_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
    const val SCOPE_CALENDAR = "https://www.googleapis.com/auth/calendar.readonly"
    private const val MAX_AGE_MS = 45 * 60 * 1000L

    // Google hands back the same cached token until it expires. Remember when we first
    // saw each one so an old token is swapped for a fresh one before it runs out.
    private val firstSeen = HashMap<String, Pair<String, Long>>()

    fun scopeString(scopes: List<String>) = "oauth2:" + scopes.joinToString(" ")

    /** Throws UserRecoverableAuthException when the user still has to agree (needs an Activity). */
    @Synchronized
    fun getToken(ctx: Context, email: String, scopes: List<String>): String {
        val scope = scopeString(scopes)
        val account = Account(email, "com.google")
        var token = GoogleAuthUtil.getToken(ctx, account, scope)
        val key = "$email|$scope"
        val seen = firstSeen[key]
        val now = System.currentTimeMillis()
        if (seen != null && seen.first == token && now - seen.second > MAX_AGE_MS) {
            GoogleAuthUtil.clearToken(ctx, token)
            token = GoogleAuthUtil.getToken(ctx, account, scope)
        }
        if (seen == null || seen.first != token) firstSeen[key] = Pair(token, now)
        return token
    }

    /** Background use: null when the account needs the user (consent, removed account, no network). */
    fun tokenOrNull(ctx: Context, email: String, scopes: List<String>): String? =
        try { getToken(ctx, email, scopes) } catch (e: Exception) { null }

    fun invalidate(ctx: Context, token: String) {
        try { GoogleAuthUtil.clearToken(ctx, token) } catch (e: Exception) { }
        synchronized(this) { firstSeen.entries.removeAll { it.value.first == token } }
    }
}
