# Shrink only: keep names readable so nothing that's looked up by name breaks.
-dontobfuscate
-ignorewarnings
# The voice engine's native code reads these classes by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
# Tag editor library uses reflection.
-keep class org.jaudiotagger.** { *; }
-keep class com.andy.jellywave.** { *; }
-keep class com.google.android.gms.cast.** { *; }
