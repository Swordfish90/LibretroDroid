# LibretroDroid
LibretroDroid is a simple C++ LibRetro frontend library for Android. It's powering [Lemuroid](https://github.com/Swordfish90/Lemuroid).

It has been tested with most 2D and 3D cores.

### Supported features:
* 2D Cores
* GL Cores
* Audio
* Gamepad events and rumble
* Serialization and Deserialization of game states
* Serialization and Deserialization of SaveRAM
* Simple shader effects (CRT and LCD)
* Touchscreen
* Microphone
* Multiple disk support
* Core variables and cheats
* Screenshots and fast-forward
* Game loading from paths, bytes, or virtual files (SAF)

### Setup
LibretroDroid can be added to a standard build.gradle file.
```
[app/build.gradle]
dependencies {
    ...
    implementation 'com.github.swordfish90:libretrodroid:<version>'
    ...
}
```

### Using a session

Create a session and attach a `SurfaceView` on the main thread. Call `start()` and `stop()` to run emulation and rendering.

```kotlin
val config = SessionConfig(
    coreFilePath = corePath,
    game = SessionConfig.GameSource.Path(gamePath),
    systemDirectory = context.filesDir.absolutePath,
    savesDirectory = context.filesDir.absolutePath,
    glesVersion = SessionConfig.GlesVersion.GLES_3,
    refreshRate = refreshRate,
)

// Create
LibretroDroidSession.create(config)
LibretroDroidSession.attach(surfaceView)
LibretroDroidSession.start()

// Destroy
LibretroDroidSession.stop()
LibretroDroidSession.detach()
LibretroDroidSession.destroy()
```
