import java.security.MessageDigest
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// Firebase needs a google-services.json registered for this package; without it the build runs and Firebase stays off.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// XOR-ed then hex, so the API key and the lookup server are not plain strings in the APK; decoded by Keys.unmask.
fun hexMask(value: String, key: Int = 0x5A): String =
    "\"" + value.toByteArray().joinToString("") { "%02x".format((it.toInt() xor key) and 0xFF) } + "\""

android {
    namespace = "com.contacts.phone.sms.call.blocker"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.contacts.phone.sms.call.blocker"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        // Google's test AdMob app id; release reads admob.appId from local.properties.
        manifestPlaceholders["admobAppId"] = "ca-app-pub-3940256099942544~3347511713"
        buildConfigField("String", "CS_API_KEY", hexMask(localProps.getProperty("contactsaver.apiKey", "")))
        buildConfigField("String", "CS_BASE_URL", hexMask("https://contact-saver.dailymorningupdate.com/"))
        buildConfigField("String", "LH_API_KEY", hexMask(localProps.getProperty("lighthouse.apiKey", "")))
    }

    buildTypes {
        release {
            optimization {
                enable = true
                keepRules { files.add(rootProject.file("app/proguard-rules.pro")) }
            }
            manifestPlaceholders["admobAppId"] = localProps.getProperty("admob.appId", "ca-app-pub-3940256099942544~3347511713")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    bundle {
        language { enableSplit = false }
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

// The owner's rule: ad_impression with its paid value never changes. Every build stops when the locked part of Revenue.kt differs,
// or when an ad's paid listener is removed or no longer reports to Revenue.paid. Update these values only when the owner asks for it.
val checkAdImpression by tasks.registering {
    val ads = file("src/main/java/com/contacts/phone/sms/call/blocker/ads")
    inputs.dir(ads)
    doLast {
        val locked = File(ads, "Revenue.kt").readText().replace("\r\n", "\n").substringAfter("// LOCKED:", "").substringBefore("// LOCK END")
        val sha = MessageDigest.getInstance("SHA-256").digest("// LOCKED:$locked".toByteArray()).joinToString("") { "%02x".format(it) }
        if (sha != "94a766cd606a50ac1f3dc7d895616bc62fecd1c6803b10ff3fff721acda98147") throw GradleException("LOCKED: the ad_impression code in Revenue.kt was changed. Undo that change.")
        val listeners = ads.walk().filter { it.extension == "kt" }.flatMap { it.readLines() }.filter { "setOnPaidEventListener" in it }.toList()
        if (listeners.size < 6 || listeners.any { "Revenue.paid(" !in it }) throw GradleException("LOCKED: an ad no longer sends its paid value to Revenue.paid. Undo that change.")
    }
}
tasks.named("preBuild") { dependsOn(checkAdImpression) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.recyclerview)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.libphonenumber)
    implementation(libs.libphonenumber.geocoder)
    implementation(libs.libphonenumber.carrier)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("io.lighthouse:light-house:0.8.2")
    implementation("io.lighthouse:light-house-extended:0.8.2")
    implementation("com.google.firebase:firebase-config:22.1.0")
    implementation("com.google.firebase:firebase-analytics:22.3.0")
    implementation("com.google.firebase:firebase-crashlytics:21.0.1")
    implementation("com.google.android.gms:play-services-ads:25.5.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")
    implementation("com.google.ads.mediation:facebook:6.22.1.0")
    implementation("androidx.browser:browser:1.8.0")
    implementation("com.google.android.play:app-update-ktx:2.1.0")
    implementation("com.google.android.play:review-ktx:2.0.2")
    implementation("io.coil-kt:coil:2.7.0")
    testImplementation(libs.junit)
}
