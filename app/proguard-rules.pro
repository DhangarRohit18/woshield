# Add project specific ProGuard rules here.
# Keep generic signatures and annotations for Gson, Retrofit, and Firebase RTDB serialization.
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# Preserve app models, activities, services, and receivers for Firebase/Gson/reflection
-keep class com.example.woshield.** { *; }

# Retrofit & OkHttp
-dontwarn retrofit2.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**

# Gson
-keep class com.google.gson.** { *; }

# Cloud Firestore & Cloudinary
-keepattributes Exceptions
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <fields>;
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.IgnoreExtraProperties <fields>;
}
-dontwarn com.cloudinary.**

# WorkManager
-keep class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
