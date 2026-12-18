package com.craft.capturespace.data

import android.content.Context
import com.craft.capturespace.App
import com.craft.capturespace.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.text.DateFormat
import java.time.Instant
import java.util.Date
import javax.net.ssl.HttpsURLConnection

/**
 * Checks GitHub Releases API (`Filmowca/MindMyLo`, tag `mindmylo-latest`) for a newer `MindMylo.apk`.
 * Never transmits user data; optional silent background check runs at most once every 7 days.
 */
object UpdateChecker {
    private const val API_URL = "https://api.github.com/repos/Filmowca/MindMyLo/releases/tags/mindmylo-latest"
    const val FALLBACK_DOWNLOAD_URL = "https://github.com/Filmowca/MindMyLo/releases/latest/download/MindMylo.apk"
    private const val SEVEN_DAYS_MS = 7L * 24L * 3600_000L

    sealed class Outcome {
        data class UpdateAvailable(val versionLabel: String, val downloadUrl: String) : Outcome()
        data class UpToDate(val currentVersion: String) : Outcome()
        data class Error(val message: String) : Outcome()
    }

    suspend fun checkNow(ctx: Context): Outcome = withContext(Dispatchers.IO) {
        val appCtx = ctx.applicationContext
        val s = App.instance.settings
        try {
            val json = fetchReleaseJson()
            s.lastUpdateCheckMs = System.currentTimeMillis()
            val eval = evaluate(appCtx, json)
            if (eval is Outcome.UpdateAvailable) {
                s.cachedUpdateUrl = eval.downloadUrl
                s.cachedUpdateLabel = eval.versionLabel
            } else if (eval is Outcome.UpToDate) {
                s.cachedUpdateUrl = ""
                s.cachedUpdateLabel = ""
            }
            eval
        } catch (e: Exception) {
            Outcome.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    suspend fun silentCheckIfDue(ctx: Context) = withContext(Dispatchers.IO) {
        val s = App.instance.settings
        if (!s.autoUpdateCheck) return@withContext
        val now = System.currentTimeMillis()
        if (now - s.lastUpdateCheckMs < SEVEN_DAYS_MS) return@withContext
        runCatching {
            val json = fetchReleaseJson()
            s.lastUpdateCheckMs = now
            val eval = evaluate(ctx.applicationContext, json)
            if (eval is Outcome.UpdateAvailable) {
                s.cachedUpdateUrl = eval.downloadUrl
                s.cachedUpdateLabel = eval.versionLabel
            } else if (eval is Outcome.UpToDate) {
                s.cachedUpdateUrl = ""
                s.cachedUpdateLabel = ""
            }
        }
    }

    private fun fetchReleaseJson(): JSONObject {
        val conn = (URL(API_URL).openConnection() as HttpsURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7_000
            readTimeout = 7_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "MindMylo-Android")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) error("HTTP $code")
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    private fun evaluate(ctx: Context, rel: JSONObject): Outcome {
        val pkg = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val localVer = pkg.versionName ?: "1.5.0"
        val buildTsMs = runCatching { ctx.getString(R.string.build_timestamp_ms).toLongOrNull() ?: 0L }.getOrDefault(0L)
        val installUpdatedMs = pkg.lastUpdateTime

        val assets = rel.optJSONArray("assets")
        var apkUrl = ""
        var apkUpdatedIso = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                val name = a.optString("name")
                if (name.equals("MindMylo.apk", ignoreCase = true) || name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.optString("browser_download_url")
                    apkUpdatedIso = a.optString("updated_at").ifBlank { a.optString("created_at") }
                    break
                }
            }
        }
        if (apkUrl.isBlank()) apkUrl = FALLBACK_DOWNLOAD_URL
        val remoteIso = apkUpdatedIso.ifBlank { rel.optString("published_at") }
        val remoteMs = runCatching { Instant.parse(remoteIso).toEpochMilli() }.getOrDefault(0L)

        // Check semantic version in release title / tag if present
        val titleAndTag = rel.optString("name") + " " + rel.optString("tag_name")
        val semverMatch = Regex("""\bv?(\d+\.\d+\.\d+)\b""").find(titleAndTag)?.groupValues?.getOrNull(1)
        val semverNewer = semverMatch != null && compareSemver(semverMatch, localVer) > 0

        // For rolling mindmylo-latest builds, compare asset upload timestamp against this APK's build/install time
        // (with a 10-minute grace window so the APK uploaded seconds after its own CI build is treated as current).
        val localBaselineMs = maxOf(
            if (buildTsMs > 0L) buildTsMs + 10 * 60_000L else 0L,
            installUpdatedMs + 2 * 60_000L,
        )
        val timestampNewer = remoteMs > 0L && localBaselineMs > 0L && remoteMs > localBaselineMs

        if (!semverNewer && !timestampNewer) {
            return Outcome.UpToDate(localVer)
        }

        val commitShort = Regex("""commit\s+`?([0-9a-f]{7,10})`?""", RegexOption.IGNORE_CASE)
            .find(rel.optString("body"))
            ?.groupValues
            ?.getOrNull(1)
        val dateStr = if (remoteMs > 0L) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(remoteMs))
        } else ""
        val label = listOfNotNull(
            semverMatch?.let { "v$it" },
            commitShort?.let { "#$it" },
            dateStr.takeIf { it.isNotBlank() },
        ).joinToString(" · ").ifBlank { "mindmylo-latest" }

        return Outcome.UpdateAvailable(label, apkUrl)
    }

    private fun compareSemver(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
