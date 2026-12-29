# Keep referenced Google API GenericData/GenericJson models (Sheets/Drive/HttpHeaders/GoogleJsonError)
# under R8 Full Mode, including response-only DTOs instantiated exclusively via reflection (e.g. GridProperties).
# allowobfuscation lets R8 obfuscate DTO class names while preserving <init>() and @Key field names.
-if class * extends com.google.api.client.util.GenericData
-keep,allowobfuscation class <1> {
    <init>();
    @com.google.api.client.util.Key <fields>;
}
-keep,allowobfuscation class com.google.api.client.googleapis.json.GoogleJsonError** {
    <init>();
    @com.google.api.client.util.Key <fields>;
}

# org.apache.httpcomponents is intentionally excluded in build.gradle.kts (app uses NetHttpTransport)
-dontwarn org.apache.http.**

# pdfbox-android optional crypto/awt desktop references not used for text extraction
-dontwarn org.bouncycastle.**
-dontwarn com.tom_roush.pdfbox.**
-dontwarn java.awt.**
