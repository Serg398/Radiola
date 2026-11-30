# JNI exports and FindClass/GetMethodID use these exact JVM names and constructors.
-keep class com.example.sdr.NativeSdr { *; }
-keep class com.example.sdr.NativeFtx { *; }
-keep class com.example.sdr.audio.HamNoiseNative { *; }
-keep class com.example.sdr.SpectrumFrame { *; }
-keep class com.example.sdr.RdsFrame { *; }
# Keep the critical DSP adapter APIs testable while allowing optimization of their bodies.
-keep,allowoptimization class com.example.sdr.decoders.cw.** { *; }
-keep,allowoptimization class com.example.sdr.audio.HamNoiseProcessor { *; }
-keep,allowoptimization class com.example.sdr.audio.HamNoiseSettings$Config { *; }

# ONNX uses JNI.
-keep class ai.onnxruntime.** { *; }
