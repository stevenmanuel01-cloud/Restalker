# 1.1.13 (Play Console, 2026-12-01: "DEX code optimization ... Obfuscation 0 %", to be put right by February 2027): the store's file is
# packed by R8. The app's OWN code is kept whole and under its own names - the page parts call into it by name (the bridge to the
# built-in browser), its saved data and its link messages are read by name, and a crash report must be readable as it is. What R8
# shrinks and renames is the libraries the app carries (the screen toolkit, the QR code reader, Kotlin's own library): that is where
# the size and the speed are. The unpacking file (mapping.txt) goes into the bundle by itself.
-keep class com.restalker.mobile.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-dontwarn com.google.zxing.**
-dontwarn org.jetbrains.annotations.**
