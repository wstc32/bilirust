-keep class org.bili.rust.bridge.** { *; }
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
