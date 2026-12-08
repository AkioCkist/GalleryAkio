# Project-specific R8 rules. Compose, Coil and Media3 ship their own consumer rules.

# GPUImage's YUV helper is looked up from native code by name.
-keep class jp.co.cyberagent.android.gpuimage.GPUImageNativeLibrary { *; }

# Image decoders whose native code reaches back into these classes by name.
-keep class com.t8rin.raw_coder.** { *; }
-keep class com.t8rin.tiff_coder.** { *; }
-keep class org.beyka.tiffbitmapfactory.** { *; }
-keep class com.gemalto.jp2.** { *; }
-keep class com.awxkee.jxlcoderlibjxl.** { *; }

# libVLC ships no rules, and its native code reaches these classes by name.
-keep class org.videolan.libvlc.** { *; }

# ML Kit (face detection in the editor) builds its clients from registrars named in the
# merged manifest, created by reflection through their no-arg constructor. R8 full mode
# keeps the classes but drops those constructors, and the first detector then crashes
# with an NPE in MultiFlavorDetectorCreator.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
