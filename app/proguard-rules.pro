# Keep Tesseract4Android and Leptonica JNI classes and native callbacks
-keep class com.googlecode.tesseract.** { *; }
-keep class com.googlecode.leptonica.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn com.googlecode.tesseract.**
-dontwarn com.googlecode.leptonica.**
