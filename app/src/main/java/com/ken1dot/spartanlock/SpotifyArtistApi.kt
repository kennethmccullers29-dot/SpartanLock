package com.ken1dot.spartanlock

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

internal object SpotifyArtistApi {
    private const val REDIRECT = "spartanlock://spotify-callback"
    private const val PREFS = "spotify_artist_api"

    fun clientId(context: Context) = prefs(context).getString("client_id", "").orEmpty()
    fun connected(context: Context) = prefs(context).contains("refresh_token") || prefs(context).contains("access_token")

    fun connect(context: Context, clientId: String) {
        require(clientId.isNotBlank())
        val random = ByteArray(64).also(SecureRandom()::nextBytes)
        val verifier = Base64.encodeToString(random, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val state = Base64.encodeToString(ByteArray(24).also(SecureRandom()::nextBytes), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        prefs(context).edit().putString("client_id", clientId.trim()).putString("verifier", verifier)
            .putString("state", state).apply()
        LockMediaStore.refreshSpotifyArtwork()
        val auth = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("state", state).build()
        context.startActivity(Intent(Intent.ACTION_VIEW, auth).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun completeAuthorization(context: Context, uri: Uri) {
        val p = prefs(context)
        val state = uri.getQueryParameter("state")
        val code = uri.getQueryParameter("code")
        val verifier = p.getString("verifier", null)
        if (state != p.getString("state", null) || code == null || verifier == null) return
        p.edit().remove("state").remove("verifier").apply()
        val result = tokenRequest(context, mapOf(
            "client_id" to clientId(context), "grant_type" to "authorization_code", "code" to code,
            "redirect_uri" to REDIRECT, "code_verifier" to verifier
        ))
        saveToken(context, result)
    }

    fun disconnect(context: Context) {
        prefs(context).edit().clear().apply()
        LockMediaStore.refreshSpotifyArtwork()
    }

    fun artistArtwork(context: Context, artist: String): Pair<android.graphics.Bitmap?, String?> {
        val token = accessToken(context) ?: return null to null
        val query = URLEncoder.encode("artist:$artist", Charsets.UTF_8.name())
        val json = get("https://api.spotify.com/v1/search?q=$query&type=artist&limit=5", token)
        val items = json.getJSONObject("artists").getJSONArray("items")
        val exact = (0 until items.length()).map(items::getJSONObject).firstOrNull {
            it.getString("name").trim().equals(artist.trim(), ignoreCase = true)
        } ?: return null to null
        val images = exact.optJSONArray("images") ?: return null to exact.optJSONObject("external_urls")?.optString("spotify")
        val image = (0 until images.length()).map(images::getJSONObject)
            .maxByOrNull { it.optInt("width") * it.optInt("height") }?.optString("url")
        val bitmap = image?.let { url ->
            (URL(url).openConnection() as HttpURLConnection).run {
                connectTimeout = 10_000; readTimeout = 10_000
                try { inputStream.use(android.graphics.BitmapFactory::decodeStream) } finally { disconnect() }
            }
        }
        return bitmap to exact.getJSONObject("external_urls").optString("spotify").takeIf(String::isNotBlank)
    }

    private fun accessToken(context: Context): String? {
        val p = prefs(context)
        val token = p.getString("access_token", null)
        if (token != null && p.getLong("expires_at", 0L) > System.currentTimeMillis() + 60_000L) return token
        val refresh = p.getString("refresh_token", null) ?: return null
        val result = tokenRequest(context, mapOf(
            "client_id" to clientId(context), "grant_type" to "refresh_token", "refresh_token" to refresh
        ))
        saveToken(context, result)
        return result?.optString("access_token")?.takeIf(String::isNotBlank)
    }

    private fun saveToken(context: Context, result: JSONObject?) {
        if (result == null) return
        val p = prefs(context)
        p.edit().putString("access_token", result.optString("access_token"))
            .putLong("expires_at", System.currentTimeMillis() + result.optLong("expires_in") * 1000L)
            .apply {
                result.optString("refresh_token").takeIf(String::isNotBlank)?.let { putString("refresh_token", it) }
            }.apply()
    }

    private fun tokenRequest(context: Context, fields: Map<String, String>): JSONObject? = try {
        val connection = URL("https://accounts.spotify.com/api/token").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"; connection.doOutput = true
        connection.connectTimeout = 10_000; connection.readTimeout = 10_000
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        val body = fields.entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        connection.outputStream.use { it.write(body.toByteArray()) }
        try { JSONObject(connection.inputStream.bufferedReader().use { it.readText() }) } finally { connection.disconnect() }
    } catch (_: Exception) { null }

    private fun get(url: String, token: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000; connection.readTimeout = 10_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        return try { JSONObject(connection.inputStream.bufferedReader().use { it.readText() }) }
        finally { connection.disconnect() }
    }

    private fun enc(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

internal class SpotifyAuthActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.data?.let { uri -> Thread {
            SpotifyArtistApi.completeAuthorization(applicationContext, uri)
            runOnUiThread { LockMediaStore.refreshSessions(); LockMediaStore.refreshSpotifyArtwork(); finish() }
        }.start() } ?: finish()
    }
}
