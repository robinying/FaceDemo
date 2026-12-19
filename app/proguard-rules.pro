# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# --- OpenCV Rules ---
-keep class org.opencv.** { *; }
-keep interface org.opencv.** { *; }

# --- ONNX Runtime ---
-keep class ai.onnxruntime.** { *; }
-keep interface ai.onnxruntime.** { *; }

# --- Google ML Kit Face Detection ---
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_face.** { *; }
-dontwarn com.google.mlkit.**

# Keep JNI methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# --- Android Components ---
# R8 automatically keeps components declared in AndroidManifest.xml,
# but if you use reflection to access them, add rules here.

# --- Coroutines ---
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.android.AndroidExceptionPreHandler {
    <init>();
}

# --- General ---
# Keep all Enum values as they might be used by reflection or serialization
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Keep Parcelable creators
-keep class * implements android.os.Parcelable {
  public static final android.os.Parcelable$Creator *;
}
