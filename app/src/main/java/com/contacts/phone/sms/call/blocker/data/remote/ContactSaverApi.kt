package com.contacts.phone.sms.call.blocker.data.remote

import com.contacts.phone.sms.call.blocker.BuildConfig
import com.contacts.phone.sms.call.blocker.Keys
import com.google.gson.JsonObject
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Query
import java.util.Locale
import java.util.concurrent.TimeUnit

/** contact-saver API, the same backend as the CallerIDNumReveal app. */
interface ContactSaverApi {
    @GET("similar-phone-number")
    suspend fun lookup(@Query("phone") phone: String): Response<PhoneResponse>

    /** Multipart: `file` = CSV `phoneNumber,displayName,city,state,pincode`, `deviceId`. The server rejects other fields. */
    @Multipart
    @POST("android/upload/contacts")
    suspend fun upload(@Part file: MultipartBody.Part, @Part("deviceId") deviceId: RequestBody): Response<JsonObject>

    /** Deletes every row stored under this deviceId; any 2xx (also `deleted: 0`) is success. */
    @DELETE("android/upload/contacts")
    suspend fun delete(@Query("deviceId") deviceId: String): Response<JsonObject>
}

object ContactSaverClient {
    private val apiKey by lazy { Keys.unmask(BuildConfig.CS_API_KEY) }

    val api: ContactSaverApi by lazy {
        val http = OkHttpClient.Builder()
            .addInterceptor { it.proceed(it.request().newBuilder().header("x-api-key", apiKey).build()) }
            .connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder().baseUrl(Keys.unmask(BuildConfig.CS_BASE_URL)).client(http).addConverterFactory(GsonConverterFactory.create()).build()
            .create(ContactSaverApi::class.java)
    }
}

/**
 * `similar-phone-number` response:
 * `{ success, count, country: "IN", spam, location: {city,state,pincode}, data: [{name, carrier, is_spam, …}] }`.
 * Older per-item fields are read as a fallback. All nullable: Gson ignores Kotlin defaults.
 */
data class PhoneResponse(
    val success: Boolean? = null,
    val country: String? = null,
    val spam: Boolean? = null,
    val location: PhoneLocation? = null,
    val data: List<PhoneData?>? = null,
) {
    val names get() = data.orEmpty().mapNotNull { it?.name?.trim()?.takeIf(String::isNotEmpty) }
    /** Each distinct name (case ignored) with how many people saved the number under it, most common first. */
    val aka get() = names.groupBy { it.lowercase(Locale.ROOT) }.values.map { it.first() to it.size }.sortedByDescending { it.second }
    val isSpam get() = spam == true || data.orEmpty().any { it?.is_spam == true || it?.is_user_spam == true }
    val carrier get() = data.orEmpty().firstNotNullOfOrNull { it?.carrier?.trim()?.takeIf(String::isNotEmpty) }
    private val area get() = location?.takeIf { it.text != null } ?: data.orEmpty().firstNotNullOfOrNull { it?.location?.takeIf { l -> l.text != null } }
    private val countryName: String?
        get() {
            val c = country?.trim()?.takeIf(String::isNotEmpty)
                ?: data.orEmpty().firstNotNullOfOrNull { it?.country?.trim()?.takeIf(String::isNotEmpty) } ?: return null
            return if (c.length == 2) Locale("", c.uppercase(Locale.ROOT)).displayCountry.ifBlank { c } else c
        }

    /** "Junagadh, Gujarat, India". */
    val place get() = listOfNotNull(area?.text, countryName).joinToString(", ").ifBlank { null }
}

@Suppress("PropertyName") // JSON field names
data class PhoneData(
    val name: String? = null, val carrier: String? = null, val country: String? = null,
    val is_spam: Boolean? = null, val is_user_spam: Boolean? = null, val location: PhoneLocation? = null,
)

data class PhoneLocation(val city: String? = null, val state: String? = null, val pincode: String? = null) {
    val text get() = listOf(city, state).mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }.distinct().joinToString(", ").ifBlank { null }
}
