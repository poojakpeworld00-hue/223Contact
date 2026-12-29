-keepattributes Signature,*Annotation*,EnclosingMethod,InnerClasses,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Retrofit + Gson: response models are read by reflection
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep class com.contacts.phone.sms.call.blocker.data.remote.** { *; }
-keep class com.contacts.phone.sms.call.blocker.domain.model.** { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Components named in the manifest and fragments named in the nav graph
-keep class com.contacts.phone.sms.call.blocker.call.** { *; }
-keep class * extends androidx.fragment.app.Fragment { <init>(); }

# Ads
-dontwarn com.google.android.gms.**
-dontwarn com.facebook.ads.**
-dontwarn com.google.android.play.core.**

# Room (WorkManager's database, pulled in by the ad SDK) builds *_Impl by reflection. In R8 full mode (AGP 9 default) Room's
# own `-keep class * extends RoomDatabase` no longer keeps the no-arg constructor -> crash at launch. Same rule as the reference.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
