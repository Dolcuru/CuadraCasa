# Navigation 3 NavKeySerializer serializa nombres de clase en SavedState entre actualizaciones
-keepnames class * implements androidx.navigation3.runtime.NavKey

# ML Kit GenAI Prompt API Structured Output (@Generable + KSP *_GeneratedProvider)
-keep class cl.cuadracasa.app.data.receipt.StructuredSimpleReceipt { *; }
-keep class cl.cuadracasa.app.data.receipt.StructuredSimpleReceipt_GeneratedProvider { *; }
-keep class cl.cuadracasa.app.data.receipt.StructuredReceiptItem { *; }
-keep class cl.cuadracasa.app.data.receipt.StructuredReceiptItem_GeneratedProvider { *; }
-keep class cl.cuadracasa.app.data.receipt.StructuredDetailedReceipt { *; }
-keep class cl.cuadracasa.app.data.receipt.StructuredDetailedReceipt_GeneratedProvider { *; }

# pdfbox-android optional crypto/awt/jp2 references not used for text extraction
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn com.gemalto.jp2.JP2Decoder
