# Keep sherpa-onnx JNI config classes and fields accessed from native code
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
