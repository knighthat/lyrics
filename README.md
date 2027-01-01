# lyrics

Finds synced lyrics for a song, and reads them. Kotlin Multiplatform, on [Ktor](https://ktor.io):
Android, JVM (desktop), iOS, macOS, tvOS, watchOS, Linux, Windows, JavaScript and Wasm.

| Source | Gives |
|---|---|
| [LRCLIB](https://lrclib.net) | Plain, LRC, and word timing from its lyricsfile |
| [Better Lyrics](https://github.com/boidushya/better-lyrics) | TTML, mostly timed per word |
| LyricsPlus (the server of YouLy+) | Its own JSON, mostly timed per word, asked on a few mirrors |
| [Lyrically API](https://lyrics.paxsenix.org) (Paxsenix) | Apple Music's TTML, mostly timed per word |
| KuGou | KRC, timed per word, strong on Chinese and other Asian songs |
| YouTube Music | Plain lyrics of its own songs, by the id of the video, with who provided them |

`parseLyrics` reads what they give, and what you stored, as plain text, timed lines, or lines with
timed words and background vocals.

## Supported platforms

| Platform | Targets |
|---|---|
| Android (minSdk 24) | `android` |
| JVM (desktop, server) | `jvm` |
| iOS | `iosArm64`, `iosSimulatorArm64`, `iosX64` |
| macOS | `macosArm64` |
| tvOS | `tvosArm64`, `tvosSimulatorArm64` |
| watchOS | `watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64` |
| Linux | `linuxX64`, `linuxArm64` |
| Windows | `mingwX64` |
| JavaScript | `js` (browser, Node.js) |
| Wasm | `wasmJs` (browser, Node.js) |

The library depends on Ktor's client core only. **The `HttpClient` is yours**, so you pick the
engine: OkHttp on Android, CIO on the JVM, Darwin on Apple systems, Curl on Linux, WinHttp on
Windows and Ktor's JS engine in a browser or on Node.js. Each [example](examples) shows its own.

In a browser no `User-Agent` header is sent, and each service has to allow requests from your
page's origin (CORS).

## Examples

[`examples`](examples) has a small program for each kind of platform: desktop, Android, browser,
Node.js, native Linux, Windows and macOS, and Apple devices.

## Implement

Releases are on [Maven Central](https://central.sonatype.com/artifact/me.knighthat/lyrics), one
version a day named `YYYY-MM-DD` when something changed. Take the newest from the
[releases](https://github.com/knighthat/lyrics/releases).

Maven Central is a default repository in most projects. If yours doesn't have it, in
`settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
```

Then the library, and an engine for your platform. In a Kotlin Multiplatform project, in the common
source set:

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("me.knighthat:lyrics:<version>")
        }
        jvmMain.dependencies {
            implementation("io.ktor:ktor-client-cio:<ktor version>")
        }
    }
}
```

In an Android or a JVM only project, the same lines go in `dependencies { }`.

## Use

Make the sources with your client, and give them to a finder:

```kotlin
val client = HttpClient()
val json = Json { ignoreUnknownKeys = true }

val finder = LyricsFinder(
    listOf(
        LrcLibSource(client, json, "MyPlayer/1.0 (https://example.com)"),
        BetterLyricsSource(client, json),
        LyricsPlusSource(client, json),
        PaxsenixSource(client, json),
        KuGouSource(client, json),
        YouTubeSource(client, json),
    )
)
```

`YouTubeSource` only answers for songs of `Origin.YOUTUBE`, which it looks up by `songId`, the id of
the video. It uses YouTube's own undocumented API, so it may stop working without notice. It gives
plain lyrics, so put it last: the finder prefers the most finely timed.

`PaxsenixSource` finds the song in Apple's iTunes Search API, US store, then asks Paxsenix for its
lyrics. The service is often busy, which counts as a failed source. Apple limits the search to about
20 requests a minute.

`KuGouSource` uses endpoints KuGou doesn't document, so it may stop working without notice. The
lines its lyrics start with, naming the song and who made it, are left out by `parseLyrics`.

LRCLIB wants an app that names itself, and gives more requests to one with an id
(`LrcLibSource(client, json, userAgent, appId)`). An id it doesn't know is left out afterwards,
so it never costs the lyrics.

Ask for a song:

```kotlin
val query = LyricsQuery(
    songId = "dQw4w9WgXcQ",
    origin = Origin.YOUTUBE,
    title = "Never Gonna Give You Up",
    artists = listOf("Rick Astley"),
    album = "Whenever You Need Somebody",
    duration = 213.seconds,
)

val found = try {
    finder.find(query, wanted = LyricsSync.WORD)
} catch (e: LyricsException) {
    null // nothing was found and a source couldn't be reached, so asking later may help
}
```

The sources are asked one after another, never at the same time, as some limit how often a client
may ask. The finder stops at the first lyrics timed at least as finely as `wanted`. When none is,
it gives the most finely timed it found, from the earliest source among equals. A source that fails
is skipped. `null` means no source has the song. The `duration` tells versions of a song apart.

Read what was found:

```kotlin
when (val lyrics = parseLyrics(found.text)) {
    is PlainLyrics -> show(lyrics.text)
    is SyncedLyrics -> lyrics.lines.forEach { line ->
        // line.start, line.end, line.text, line.background
        // line.words, when the source timed words or syllables
    }
}
```

`found.sync` says how finely the lyrics are timed (`NONE`, `LINE` or `WORD`), and `found.credit` who
the source names as the provider, which you should show with them. `lyrics.coarsenedTo(LyricsSync.LINE)`
drops the word timing, for a player that shows lines.

To skip a source, like one already asked, `finder.find(query, exclude = setOf(LyricsProvider.LRCLIB))`.
`finder.source(provider)` gives one source of the finder.

When a service answers with `429 Too Many Requests`, LRCLIB's source waits for what `Retry-After`
says, with some jitter, and asks once more. It gives up on a wait longer than 5 seconds, so the
next source is asked.

With Koin:

```kotlin
single { HttpClient() }
single { Json { ignoreUnknownKeys = true } }
single { LyricsFinder(listOf(LrcLibSource(get(), get(), USER_AGENT), BetterLyricsSource(get(), get()), LyricsPlusSource(get(), get()), YouTubeSource(get(), get()))) }
```

## Tests

`./gradlew jvmTest` (and `allTests`) run offline: a mocked client answers the sources.

## Tests on the real services

`./gradlew liveTests` runs only the tests that ask LRCLIB, Better Lyrics, LyricsPlus, Paxsenix, KuGou and YouTube Music for a
well-known song. They need the network, nothing else. A service that is down, or doesn't have the
song, fails a test, which is the point, but look at the message before blaming the library.
