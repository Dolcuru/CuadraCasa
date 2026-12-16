# Keep Google API models and @Key-annotated fields used reflectively by google-http-client/Gson
-keep class com.google.api.services.sheets.** { *; }
-keep class com.google.api.services.drive.** { *; }
-keep class com.google.api.client.googleapis.json.** { *; }
-keep class com.google.api.client.json.** { *; }
-keepclassmembers class * {
    @com.google.api.client.util.Key <fields>;
}
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault

# org.apache.httpcomponents is intentionally excluded in build.gradle.kts (app uses NetHttpTransport)
-dontwarn org.apache.http.**

# pdfbox-android optional crypto/awt desktop references not used for text extraction
-dontwarn org.bouncycastle.**
-dontwarn com.tom_roush.pdfbox.**
-dontwarn java.awt.**

# WorkManager 2.9.x consumer rules omit constructors under AGP 9 R8 strictFullModeForKeepRules
-keep class * extends androidx.work.InputMerger { public <init>(); }
-keep class * extends androidx.work.ListenableWorker { public <init>(android.content.Context, androidx.work.WorkerParameters); }
