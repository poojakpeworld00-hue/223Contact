package com.contacts.phone.sms.call.blocker.data.repository

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Log
import com.contacts.phone.sms.call.blocker.BuildConfig
import com.contacts.phone.sms.call.blocker.data.local.SettingsStore
import com.contacts.phone.sms.call.blocker.data.remote.ContactSaverApi
import com.contacts.phone.sms.call.blocker.data.source.NumberInfoSource
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.RemoteCaller
import com.contacts.phone.sms.call.blocker.domain.repository.CallerDirectoryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class CallerDirectoryRepositoryImpl(
    context: Context,
    private val api: () -> ContactSaverApi,
    private val numbers: NumberInfoSource,
    private val store: SettingsStore,
) : CallerDirectoryRepository {
    private val ctx = context.applicationContext
    private class Cached(val caller: RemoteCaller?, val at: Long)
    /** The caller card and the after-call screen of one call share one request. */
    private val cache = ConcurrentHashMap<String, Cached>()
    /** Names the lookup API gave, by E.164 number: the fallback when the API cannot be reached. */
    private val names = ctx.getSharedPreferences("caller_names", Context.MODE_PRIVATE)

    override suspend fun lookup(e164: String): RemoteCaller? {
        cache[e164]?.takeIf { System.currentTimeMillis() - it.at < CACHE_MS }?.let { return it.caller }
        val r = try {
            withTimeoutOrNull(TIMEOUT_MS) { api().lookup(e164) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("lookup failed: ${e.javaClass.simpleName}")
            return remembered(e164) // offline: no cache entry, so the next lookup retries
        } ?: return remembered(e164)
        val b = r.body()
        val caller = if (r.isSuccessful && b?.success == true) b.aka.let { RemoteCaller(it.firstOrNull()?.first, b.isSpam, b.place, b.carrier, it) } else null
        log("lookup HTTP ${r.code()} name=${caller?.name != null} spam=${caller?.spam}")
        if (r.isSuccessful) cache[e164] = Cached(caller, System.currentTimeMillis())
        caller?.name?.let { names.edit().putString(e164, it).apply() }
        return caller ?: if (r.isSuccessful) null else remembered(e164)
    }

    /**
     * API unreachable or failing: the name an earlier lookup of this number gave (as in the reference app), nothing more is claimed.
     * shortcut: one prefs entry per looked-up number, never trimmed; move to a capped table if lookups grow into the thousands.
     */
    private fun remembered(e164: String): RemoteCaller? =
        names.getString(e164, null)?.let { RemoteCaller(it, spam = false, place = null, carrier = null) }?.also { log("lookup offline: remembered name") }

    override suspend fun upload(contacts: List<Contact>): Boolean = withContext(Dispatchers.IO) {
        // Release only: test installs never send a phone book to the server (Settings hides Data Deletion to match).
        if (BuildConfig.DEBUG) return@withContext false.also { log("upload skipped: debug build") }
        val rows = numbers.uploadRows(contacts.map { it.name to it.number })
        if (rows.isEmpty()) return@withContext false
        val csv = buildString {
            append("phoneNumber,displayName,city,state,pincode\n")
            rows.forEach { r -> append(listOf(r.e164, r.name, r.city, r.state, null).joinToString(",") { csv(it.orEmpty()) }).append('\n') }
        }
        // Built in memory, so no plain-text copy of the phone book is left in cacheDir.
        val file = MultipartBody.Part.createFormData("file", "contacts.csv", csv.toRequestBody("text/csv".toMediaType()))
        runCatching { api().upload(file, deviceId().toRequestBody("text/plain".toMediaType())) }
            .onFailure { if (it is CancellationException) throw it; log("upload failed: ${it.javaClass.simpleName}") }
            .getOrNull()?.let { log("upload ${rows.size} rows → HTTP ${it.code()}"); it.isSuccessful } ?: false
    }

    override suspend fun deleteUploaded(): Boolean =
        runCatching { api().delete(deviceId()).also { log("delete → HTTP ${it.code()}, deleted ${it.body()?.get("deleted") ?: "?"} rows") }.isSuccessful }
            .onFailure { if (it is CancellationException) throw it }.getOrDefault(false)

    /** ANDROID_ID survives a reinstall, so uploads stay deletable; a stored UUID when it is missing or the known-broken value. */
    @SuppressLint("HardwareIds")
    private fun deviceId(): String {
        val id = runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()?.trim()?.lowercase()
        if (id != null && id != "9774d56d682e549c" && VALID_ID.matches(id)) return id
        return store.uploaderId ?: UUID.randomUUID().toString().also { store.uploaderId = it }
    }

    private fun csv(v: String) = "\"" + v.replace("\"", "\"\"") + "\""

    /** Debug only, and never the number or name: they are personal data. */
    private fun log(msg: String) { if (BuildConfig.DEBUG) Log.i("LookupApi", msg) }

    private companion object {
        const val TIMEOUT_MS = 8_000L
        const val CACHE_MS = 10 * 60_000L
        val VALID_ID = Regex("^[a-z0-9_-]{8,64}$")
    }
}
