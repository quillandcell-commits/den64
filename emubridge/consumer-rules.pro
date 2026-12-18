# JNI: methods are bound by name with RegisterNatives.
-keep class com.quillandcell.den64.bridge.NativeBridge { native <methods>; }
# .7z reader: JNI functions are found by their Java_..._SevenZip_* symbol names.
-keep class com.quillandcell.den64.bridge.SevenZip { native <methods>; }
