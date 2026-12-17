-keepclassmembers class * implements com.swordfish.libretrodroid.LibretroDroid$NativeCallbacks {
    public void onRumbleEvent(int, float, float);
}

# AndroidX graphics-core logs every render request at verbose level. Remove only
# its logging helper when the consuming application enables R8 optimization.
-assumenosideeffects class androidx.graphics.opengl.GLThread$Companion {
    void log*(java.lang.String);
}
