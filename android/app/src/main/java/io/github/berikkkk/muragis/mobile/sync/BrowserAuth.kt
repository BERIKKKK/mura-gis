package io.github.berikkkk.muragis.mobile.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.berikkkk.muragis.core.sync.SyncException
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Google Play қызметтері жоқ құрылғыларда (мысалы, жаңа Huawei) браузер арқылы кіру — жұмыс үстеліндегі
 * main/sync/google-auth.js-тің көшірмесі: OAuth 2.0, PKCE, қайтару — 127.0.0.1 (уақытша жергілікті порт),
 * «Desktop app» клиенті (жұмыс үстелімен бір Google Cloud жобасы — бір appDataFolder; docs/SYNC.md).
 * Клиент құпиясы Google ережесі бойынша орнатылған қолданбада құпия саналмайды; репозиторийге түспейді (жинақта CI құпияларынан).
 * Жаңарту токені Android Keystore кілтімен (AES-GCM) шифрланып, қолданбаның жеке баптауларында сақталады.
 * Рұқсат — тек drive.appdata; Mura GIS серверіне ештеңе жіберілмейді.
 */
class BrowserAuth(ctx: Context, private val clientId: String, private val clientSecret: String) {
    private val app = ctx.applicationContext
    private val vault = TokenVault(app)
    @Volatile private var access: String? = null
    @Volatile private var exp = 0L
    @Volatile private var cancelled = false

    fun configured() = clientId.isNotEmpty()
    fun signedIn() = vault.load() != null
    fun cancel() { cancelled = true }

    /**
     * Браузерде кіру ([open] — сілтемені ашады; бас ағынға өзі ауысады). Қайтару келгенше (≤ 5 мин) күтеді, сосын
     * кодты токенге айырбастайды. Бас ағыннан шақырылмайды.
     */
    fun signIn(open: (String) -> Unit, timeoutMs: Long = 5 * 60_000): String {
        if (!configured()) throw SyncException("config", "OAuth client is not configured")
        cancelled = false
        val rnd = SecureRandom()
        val verifier = b64u(ByteArray(32).also { rnd.nextBytes(it) })
        val challenge = b64u(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = b64u(ByteArray(16).also { rnd.nextBytes(it) })
        val code: String
        val redirect: String
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { ss ->
            ss.soTimeout = 1000
            redirect = "http://127.0.0.1:" + ss.localPort
            open(AUTH + "?" + form(mapOf("client_id" to clientId, "redirect_uri" to redirect, "response_type" to "code", "scope" to GoogleAuth.SCOPE,
                "code_challenge" to challenge, "code_challenge_method" to "S256", "state" to state, "access_type" to "offline", "prompt" to "consent select_account")))
            val deadline = System.currentTimeMillis() + timeoutMs
            var got: String? = null
            while (got == null) {
                if (cancelled) throw SyncException("canceled", "canceled")
                if (System.currentTimeMillis() > deadline) throw SyncException("canceled", "timeout")
                val s = try { ss.accept() } catch (e: SocketTimeoutException) { continue }
                s.use { sock ->
                    sock.soTimeout = 10_000
                    val line = runCatching { sock.getInputStream().bufferedReader().readLine() }.getOrNull().orEmpty()
                    val target = line.split(' ').getOrNull(1).orEmpty()
                    val path = target.substringBefore('?')
                    val q = target.substringAfter('?', "").split('&').filter { it.contains('=') }
                        .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                    val out = sock.getOutputStream()
                    if (path != "/") { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return@use }
                    val okState = q["state"] == state
                    val c = q["code"]
                    val body = page(okState && c != null).toByteArray()
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
                    out.write(body); out.flush()
                    if (!okState) return@use                       // бөтен сұраныс — күтуді жалғастырамыз
                    if (c != null) got = c
                    else throw SyncException(if (q["error"] == "access_denied") "denied" else "auth", q["error"] ?: "no code")
                }
            }
            code = got!!
        }
        val j = post(TOKEN, mapOf("client_id" to clientId, "client_secret" to clientSecret, "code" to code, "code_verifier" to verifier,
            "grant_type" to "authorization_code", "redirect_uri" to redirect))
        val rt = j.optString("refresh_token")
        if (rt.isEmpty()) throw SyncException("auth", "no refresh token")
        vault.save(rt)
        return remember(j)
    }

    /** Жарамды кіру токені (мерзімі өтсе не [force] — жаңарту токенімен жаңартылады). */
    fun token(force: Boolean): String {
        val a = access
        if (!force && a != null && exp > System.currentTimeMillis()) return a
        val rt = vault.load() ?: throw SyncException("auth", "not signed in")
        return try {
            remember(post(TOKEN, mapOf("client_id" to clientId, "client_secret" to clientSecret, "refresh_token" to rt, "grant_type" to "refresh_token")))
        } catch (e: SyncException) { if (e.code == "auth") access = null; throw e }
    }

    /** Шығу: токен өшіріледі, Google-дағы рұқсат қайтарылады (желі болса). Құрылғыдағы деректерге тимейді. */
    fun signOut() {
        val rt = vault.load()
        access = null; exp = 0
        vault.clear()
        if (rt != null) runCatching { post(REVOKE, mapOf("token" to rt)) }
    }

    private fun remember(j: JSONObject): String {
        val t = j.optString("access_token")
        if (t.isEmpty()) throw SyncException("auth", "no token")
        access = t
        exp = System.currentTimeMillis() + j.optLong("expires_in", 3600) * 1000 - 60_000
        return t
    }

    private fun post(url: String, p: Map<String, String>): JSONObject {
        val c = try { URL(url).openConnection() as HttpURLConnection } catch (e: java.io.IOException) { throw SyncException("offline", e.message ?: "offline") }
        try {
            c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 20_000; c.readTimeout = 30_000
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            c.outputStream.use { it.write(form(p).toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val j = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (code !in 200..299) {
                val err = j.optString("error")
                if (err == "invalid_grant" || err == "invalid_client" || err == "unauthorized_client") throw SyncException("auth", j.optString("error_description").ifEmpty { err })
                if (code >= 500) throw SyncException("server", "HTTP $code")
                throw SyncException("http", j.optString("error_description").ifEmpty { err.ifEmpty { "HTTP $code" } })
            }
            return j
        } catch (e: java.io.IOException) {
            throw SyncException("offline", e.message ?: "offline")
        } finally { c.disconnect() }
    }

    /** Браузерде көрінетін бет: кіру сәтті болса — қолданбаға оралу батырмасы (SyncReturnActivity арқылы). */
    private fun page(ok: Boolean): String {
        val back = "intent://sync#Intent;scheme=muragis;package=" + app.packageName + ";end"
        val (kk, ru) = if (ok) "Кіру сәтті өтті. Mura GIS-ке оралыңыз." to "Вход выполнен. Вернитесь в Mura GIS."
            else "Кіру орындалмады. Mura GIS-ке оралып, қайта көріңіз." to "Вход не выполнен. Вернитесь в Mura GIS и попробуйте снова."
        return "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Mura GIS</title>" +
            "<style>body{font:16px/1.5 sans-serif;margin:0;padding:32px 20px;text-align:center;background:#1f2023;color:#eee}" +
            "a{display:inline-block;margin-top:20px;padding:14px 26px;border-radius:14px;background:#d9b382;color:#1f2023;text-decoration:none;font-weight:600}</style></head>" +
            "<body><h2>Mura GIS</h2><p>$kk<br><small>$ru</small></p><a href=\"$back\">Mura GIS</a></body></html>"
    }

    private fun form(p: Map<String, String>) = p.entries.joinToString("&") { URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8") }
    private fun b64u(b: ByteArray) = Base64.encodeToString(b, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    companion object {
        const val AUTH = "https://accounts.google.com/o/oauth2/v2/auth"
        const val TOKEN = "https://oauth2.googleapis.com/token"
        const val REVOKE = "https://oauth2.googleapis.com/revoke"
    }
}

/** Жаңарту токенінің қоймасы: Android Keystore кілті (шығарылмайды) + AES-GCM; шифрланған мән — жеке SharedPreferences-те. */
private class TokenVault(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("sync_auth", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }

    fun save(t: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        prefs.edit().putString(K, Base64.encodeToString(c.iv + c.doFinal(t.toByteArray()), Base64.NO_WRAP)).commit()
    }

    /** Шифры ашылмаса (мысалы, басқа құрылғыға көшірілген) — null: қайта кіру керек. */
    fun load(): String? = prefs.getString(K, null)?.let { s ->
        runCatching {
            val b = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrNull()
    }

    fun clear() { prefs.edit().remove(K).commit() }

    companion object { const val ALIAS = "mura_sync_refresh"; const val K = "rt" }
}
