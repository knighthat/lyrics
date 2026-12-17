# Examples

One small program for each kind of platform. They all do the same: ask the sources for the lyrics
of a song and show them. They run against the library in the folder above, so they always match
its code. An app of your own depends on `com.github.knighthat:lyrics` instead.

| Example | Platform | Shows |
|---|---|---|
| [`jvm`](jvm) | Desktop, server | A console program that prints the lyrics with their timing, line by line and word by word |
| [`android`](android) | Android | A screen, and the one client an app shares |
| [`web`](web) | Browser, as JavaScript and Wasm | A page with a button |
| [`node`](node) | Node.js | A console program |
| [`native`](native) | Linux, Windows, macOS without a JVM | A console program |
| [`apple`](apple) | iOS, macOS, tvOS, watchOS | What Swift sees of the library, and a SwiftUI screen |

## The client

The sources take the app's Ktor `HttpClient`, so the app picks the engine. Each example depends on
the one for its platform, and `HttpClient()` finds it:

| Platform | Engine |
|---|---|
| JVM | `ktor-client-cio` |
| Android | `ktor-client-okhttp` |
| Browser, Node.js | `ktor-client-js` |
| Linux, macOS | `ktor-client-curl` (Linux needs libcurl), `ktor-client-darwin` |
| Windows | `ktor-client-winhttp` |
| Apple devices | `ktor-client-darwin` |

The library builds on [kreate-common](https://jitpack.io/#knighthat/kreate-common), which is on
JitPack, so an app needs that repository too:

```kotlin
maven("https://jitpack.io") {
    content { includeGroupAndSubgroups("com.github.knighthat") }
}
```

## Running them

From this folder, with the wrapper of the library:

```
../gradlew :jvm:run --args="'Never Gonna Give You Up' 'Rick Astley' 213"
../gradlew :android:installDebug           # a connected device or emulator
../gradlew :web:jsBrowserDevelopmentRun    # or :web:wasmJsBrowserDevelopmentRun
../gradlew :node:jsNodeProductionRun
../gradlew :native:runDebugExecutableLinuxX64   # or MingwX64, MacosArm64
../gradlew :apple:linkDebugFrameworkIosSimulatorArm64   # on a Mac
```

An Android app needs the `INTERNET` permission, and `android.useAndroidX=true`, because kreate-common
uses `androidx.startup`.
