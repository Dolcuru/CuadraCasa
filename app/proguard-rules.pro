# Keep Google API GenericData/GenericJson models (Sheets/Drive/HttpHeaders/GoogleJsonError) and @Key fields
-keepclassmembers class * extends com.google.api.client.util.GenericData {
    <init>();
    @com.google.api.client.util.Key <fields>;
}
-keep class com.google.api.client.googleapis.json.GoogleJsonError** {
    <init>();
    @com.google.api.client.util.Key <fields>;
}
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
