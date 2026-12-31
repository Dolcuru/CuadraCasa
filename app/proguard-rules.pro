# Navigation 3 NavKeySerializer serializa nombres de clase en SavedState entre actualizaciones
-keepnames class * implements androidx.navigation3.runtime.NavKey

# pdfbox-android optional crypto/awt/jp2 references not used for text extraction
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn com.gemalto.jp2.JP2Decoder
