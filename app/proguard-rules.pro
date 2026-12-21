# Keep LibVLC JNI bridge classes intact under R8
-keep class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**
