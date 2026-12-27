# The code is public, and readable crash reports are worth more than the few KB that renaming saves.
-dontobfuscate

# Native code of PDFium and ONNX Runtime calls these classes by name.
-keep class dev.nucleusframework.pdfium.** { *; }
-keep class ai.onnxruntime.** { *; }
