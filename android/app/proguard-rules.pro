# WebRTC calls into Java classes from native code by name.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
# OkHttp ships its own rules; silence optional platform warnings.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
