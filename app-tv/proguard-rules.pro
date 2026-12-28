-keep class org.bili.rust.bridge.BiliNative {
    native <methods>;
}
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
