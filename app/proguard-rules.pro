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

# R8 full mode strips no-arg constructors of ML Kit ComponentRegistrar classes discovered reflectively
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

# Glance AppWidget ActionCallback constructors (defensive keep for R8 full mode)
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}
