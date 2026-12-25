# SMBJ / BouncyCastle use reflection and JCE providers; keep them intact.
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class net.engio.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn com.hierynomus.**
-dontwarn net.engio.**
-dontwarn org.slf4j.**
# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
