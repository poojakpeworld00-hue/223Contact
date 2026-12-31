package com.contacts.phone.sms.call.blocker.ads

import android.content.Context
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.BuildConfig
import com.contacts.phone.sms.call.blocker.di.container
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * The ad config (same format as GPSFinder): one Remote Config blob, `ad_config` in release and `debug_ad_config` in debug,
 * split into `atlas_onic` (organic) and `atlas_pid` (paid). This install's half is stored on the phone; no blob = no ads.
 */
object AdConfig {
    private const val PREFS = "ad_config"
    private const val KEY_HALF = "half"
    private const val KEY_LAUNCHES = "launches"
    const val PAID = "atlas_pid"
    const val ORGANIC = "atlas_onic"

    val blobKey: String get() = if (BuildConfig.DEBUG) "debug_ad_config" else "ad_config"

    @Volatile private var cache: Pair<String, JSONObject>? = null

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Stores this install's half of the activated blob; false (and the old values kept) when there is none or it is broken. */
    fun ingest(c: Context, blob: String? = null): Boolean {
        val raw = (blob ?: runCatching { FirebaseRemoteConfig.getInstance().getString(blobKey) }.getOrDefault(""))
            // Debug only: no blob (no Firebase in this build) = the bundled test config, so Google test ads still run.
            .ifBlank { if (BuildConfig.DEBUG) bundled(c) else "" }
        val dbg = if (BuildConfig.DEBUG) debugOverride(c) else null
        // Debug: files/ad_debug.json keys override the config (the install is forced to paid in ContactsApp).
        val half = pickHalf(raw, c.container.settings.marketingUser)?.let { h -> if (dbg == null) h else JSONObject(h).also { o -> dbg.keys().forEach { k -> o.put(k, dbg.get(k)) } }.toString() } ?: return false.also { if (raw.isNotBlank()) com.contacts.phone.sms.call.blocker.Analytics.nonFatal("rc_parse_failed:$blobKey") }
        prefs(c).edit { putString(KEY_HALF, half) }
        return true
    }

    /** res/raw/debug_ad_config.json (copy of docs/remote_config/debug_ad_config.json). */
    internal fun bundled(c: Context): String =
        runCatching { c.resources.openRawResource(com.contacts.phone.sms.call.blocker.R.raw.debug_ad_config).bufferedReader().use { it.readText() } }.getOrDefault("")

    private fun debugOverride(c: Context): JSONObject =
        runCatching { JSONObject(java.io.File(c.filesDir, "ad_debug.json").readText()) }.getOrDefault(JSONObject())

    /** The audience half of [raw] as text (the whole blob when it is not split); null when [raw] is not a JSON object. */
    internal fun pickHalf(raw: String, paid: Boolean): String? {
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (!root.has(PAID) && !root.has(ORGANIC)) return root.toString()
        return (root.optJSONObject(if (paid) PAID else ORGANIC) ?: root.optJSONObject(if (paid) ORGANIC else PAID))?.toString()
    }

    fun root(c: Context): JSONObject {
        val raw = prefs(c).getString(KEY_HALF, null).orEmpty()
        cache?.let { if (it.first == raw) return it.second }
        return (runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()).also { cache = raw to it }
    }

    fun bool(c: Context, key: String) = root(c).optBoolean(key, false)
    fun str(c: Context, key: String): String = root(c).optString(key).trim()
    fun int(c: Context, key: String, def: Int) = root(c).optInt(key, def)
    fun obj(c: Context, vararg path: String): JSONObject? = path.fold(root(c) as JSONObject?) { o, k -> o?.optJSONObject(k) }

    /** Master switch: consent allows requests, `IsAdsON`, and Google as the network. */
    fun adsOn(c: Context) = Ads.canRequestAds && bool(c, "IsAdsON") && str(c, "IsAdType").ifEmpty { "Google" }.equals("Google", true)

    /** Each format's own switch. */
    private val SWITCH = mapOf("interstitial" to "InterAds", "app_open" to "AppopenAds", "native" to "NativeAd", "banner" to "BannerAds")

    /** False only when RC [root] says `false` for [format]'s switch: a config without the key keeps its ads. */
    internal fun switchedOn(root: JSONObject, format: String) = SWITCH[format]?.let { root.optBoolean(it, true) } ?: true

    /** [adsOn], [format]'s own switch (banner, native, interstitial, app_open) and no ad-free session pausing it. */
    fun allows(c: Context, format: String) = adsOn(c) && switchedOn(root(c), format) && !AdFree.blocks(c, format)

    /** `placements.<name>.ads_on` (on unless it says false). */
    fun placementOn(c: Context, name: String) = adsOn(c) && obj(c, "placements", name)?.optBoolean("ads_on", true) != false

    fun launchCount(c: Context) = prefs(c).getInt(KEY_LAUNCHES, 0)
    fun countLaunch(c: Context) = prefs(c).edit { putInt(KEY_LAUNCHES, launchCount(c) + 1) }


    /** `inapp_flow.<screen>` piece ([piece] = banner / native / on_click / on_back), else its parent's, else `default`'s. */
    fun screenPiece(c: Context, screen: String, piece: String): JSONObject? {
        val flow = obj(c, "inapp_flow") ?: return null
        if (!flow.optBoolean("enabled", true)) return null
        // "HomeKeypad": where the Home banner lived before it became one banner for all tabs (older RC).
        val legacy = if (screen == "Home") "HomeKeypad" else null
        return listOfNotNull(screen, parent(screen), legacy, "default").firstNotNullOfOrNull { flow.optJSONObject(it)?.optJSONObject(piece) }
    }

    /**
     * `on_click` / `on_back` ([piece]) of [screen]: `default`'s block with the screen's own keys over it, so `{"enabled": false}` or
     * `{"every": 1}` is enough. With it the screen that set its own `every` and so counts by itself (null = the whole app's counter).
     */
    fun screenFlow(c: Context, screen: String, piece: String): Pair<JSONObject, String?>? {
        val flow = obj(c, "inapp_flow")?.takeIf { it.optBoolean("enabled", true) } ?: return null
        val merged = JSONObject()
        var own: String? = null
        for (name in listOfNotNull("default", parent(screen), screen)) {
            val o = flow.optJSONObject(name)?.optJSONObject(piece) ?: continue
            o.keys().forEach { merged.put(it, o.get(it)) }
            if (name != "default" && o.has("every")) own = name
        }
        return if (merged.length() == 0) null else merged to own
    }

    /** What [screen] pins at its bottom: `inapp_flow.<screen>.bottom_ad` "banner" or "native"; null = nothing. */
    fun bottomAd(c: Context, screen: String): String? {
        val flow = obj(c, "inapp_flow")?.takeIf { it.optBoolean("enabled", true) } ?: return null
        return listOfNotNull(screen, parent(screen)).map { flow.optJSONObject(it)?.optString("bottom_ad").orEmpty().trim().lowercase() }
            .firstOrNull { it.isNotEmpty() }?.takeIf { it == "banner" || it == "native" }
    }

    /** Home's tabs (HomeKeypad, HomeRecents, …) fall back to "Home", a lookup's result to "Lookup". */
    private fun parent(screen: String) = if (screen.startsWith("Home") && screen != "Home") "Home" else if (screen == "LookupResult") "Lookup" else null
}

/** One step of a flow. `link` steps carry [links]: one per run in turn, or all ([linkAll]); [inBrowser] skips the Custom Tab. */
data class Step(val type: String, val id: String = "", val links: List<String> = emptyList(), val linkAll: Boolean = false, val inBrowser: Boolean = false)

/** A step list (`on_click`, `on_back`, `on_continue`, `splash.flow`): try one (`show_one`) or all (`show_all`), on every Nth action. */
data class AdFlow(val steps: List<Step>, val showAll: Boolean, val every: Int) {
    companion object {
        fun of(type: String) = AdFlow(listOf(Step(type)), false, 1)

        fun parse(o: JSONObject?, enabledByDefault: Boolean = false): AdFlow? {
            if (o == null || !o.optBoolean("enabled", enabledByDefault)) return null
            val arr = o.optJSONArray("steps") ?: JSONArray()
            val steps = (0 until arr.length()).mapNotNull { i ->
                val s = arr.optJSONObject(i) ?: return@mapNotNull null
                if (!s.optBoolean("enabled", true)) return@mapNotNull null
                val links = s.optJSONArray("links")?.let { l -> (0 until l.length()).map { l.optString(it).trim() }.filter { it.startsWith("http") || it.startsWith("market://") } }.orEmpty()
                Step(s.optString("type").trim().lowercase(), s.optString("id").trim(), links,
                    s.optString("link_mode").trim().equals("all", true), s.optString("open_in").trim().equals("browser", true))
            }.distinctBy { it.type }
            if (steps.isEmpty()) return null
            return AdFlow(steps, o.optString("mode").trim().equals("show_all", true), o.optInt("every", 1).coerceAtLeast(1))
        }

        /** Counter step: (due now, value to store). Every Nth call is due. */
        fun next(seen: Int, every: Int): Pair<Boolean, Int> {
            val n = seen.coerceAtLeast(0) + 1
            return if (n >= every.coerceAtLeast(1)) true to 0 else false to n
        }
    }
}

/** `splash.rule`: skip the first [skip] launches, at most [max] shows (0 = no cap), then every [every]th launch. */
internal fun splashAllowed(skip: Int, max: Int, every: Int, launch: Int, shown: Int): Boolean {
    if (launch <= skip) return false
    if (max > 0 && shown >= max) return false
    return (launch - skip - 1) % every.coerceAtLeast(1) == 0
}
