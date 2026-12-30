-keep class vendor.azenith.** { *; }
-keep class android.os.ServiceManager { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-keep class com.materialkolor.** { *; }
-dontwarn org.lsposed.hiddenapibypass.**
-dontwarn com.materialkolor.**

# Strip verbose and debug log calls in release builds to shrink DEX and strings.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
