# Keep ML Kit, Tesseract4Android, and PDFBox classes for release builds
-keep class com.google.mlkit.** { *; }
-keep class com.googlecode.tesseract.** { *; }
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn com.tom_roush.pdfbox.**
