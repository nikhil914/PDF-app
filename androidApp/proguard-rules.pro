# The code is public, and readable crash reports are worth more than the few KB that renaming saves.
-dontobfuscate

# Native code of PDFium and ONNX Runtime calls these classes by name.
-keep class dev.nucleusframework.pdfium.** { *; }
-keep class ai.onnxruntime.** { *; }

# Google's document scanner finds its parts by name and calls their empty constructors.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class * implements com.google.android.datatransport.runtime.backends.BackendFactory { <init>(); }
