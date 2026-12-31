-keep class org.bili.rust.bridge.** { *; }
# Retain Log.w/Log.e for BiliPlay / BiliQuality diagnostics; only strip verbose/debug.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
