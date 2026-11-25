# SoundDrop

An Android app that turns shared videos into a playable, taggable sound library — and a
ringtone cutter.

**Download:** grab the latest APK from [Releases](../../releases/latest).

## What it does

- **Share to save** — in TikTok tap *Share → SoundDrop* and the app pulls the audio out of the
  video. Share several videos at once and all of them import.
- **Runs in the background** — imports are hosted in a data-sync foreground service with a
  progress notification, so switching back to TikTok doesn't kill the import.
- **Library** — every sound with cover, author, caption, duration and tags. Search across title,
  author, caption and tags; filter by tag; sort by newest, oldest, title, length or play count.
- **Player** — waveform you can scrub, play/pause, next/previous, shuffle, repeat off/all/one,
  playback speed, sleep timer, and a queue sheet. Playback has a media notification, lock-screen
  and Bluetooth/headset controls (Media3 `MediaSessionService`), and keeps playing when the app
  is swiped away.
- **Playlists** — create, rename, reorder (move up/down), play all, shuffle, remove, delete.
- **Ringtone cutter** — pick a start and end point, add a fade-out, then save to
  `Music/`, `Ringtones/`, `Notifications/` or `Alarms/` and optionally set it as the system default.
  Clips are written as 16-bit PCM WAV, which every ringtone picker accepts.
- **Download** — exports the untouched sound (`.m4a`, or `.mp3` when that's what the source served)
  to `Music/SoundDrop`.
- **Backup / restore** — one zip with `library.json` plus the audio and cover files. Restoring
  merges by source URL, so importing the same backup twice doesn't duplicate anything.
- **Duplicate protection** — first by canonical URL, then by an audio loudness fingerprint, so the
  same sound shared from two different videos is caught too.

## How the import works

1. Every `http(s)` link in the shared text is extracted, so multi-share and pasted text both work.
2. Each link runs through an ordered strategy chain, each with a 45 s timeout, three retries with
   exponential backoff for transient failures, and a recorded attempt log:
   `direct-media` (link already points at an audio/video file) → `tiktok-page` (TikTok's own
   `__UNIVERSAL_DATA_FOR_REHYDRATION__` JSON) → `tikwm` (public resolution endpoint) →
   `opengraph` (any page publishing `og:video` / `og:audio`).
3. The video is downloaded to the cache and its audio track is copied into a standalone `.m4a`
   with `MediaExtractor` + `MediaMuxer`. Nothing is re-encoded, so no ffmpeg and no quality loss.
   Music-only posts fall back to the source's own audio URL.
4. The file and cover are stored in app storage, a loudness fingerprint is computed, a waveform
   contour is cached, and the metadata goes into Room (SQLite).

A failed import keeps its error and a **Retry** button; the strategy log is available from the
resolver if you need to see which source broke.

## Build

Requirements: JDK 17, Android SDK 34 (`platforms;android-34`, `build-tools;34.0.0`).

```bash
./gradlew test assembleRelease        # unit tests + minified, signed release APK
./gradlew assembleDebug              # debug build
adb install app/build/outputs/apk/release/app-release.apk
```

`local.properties` must point at your SDK (`sdk.dir=/path/to/Android/Sdk`); Android Studio writes it
for you.

### Release signing

The signing key is not in this repository. Create `keystore.properties` in the project root and point
it at your own keystore:

```properties
storeFile=keystore/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

```bash
keytool -genkeypair -v -keystore keystore/release.jks -alias sounddrop \
  -keyalg RSA -keysize 2048 -validity 10000
```

Without `keystore.properties` the release build still runs, it just produces an unsigned APK.

## Code map

| Path | What lives there |
| --- | --- |
| `net/MediaResolver.kt` | Link extraction, strategy chain, retries, diagnostics, downloads |
| `imports/ImportManager.kt` | The resolve → download → extract → save pipeline, dedupe |
| `imports/ImportService.kt` | Foreground service + progress notification for imports |
| `audio/AudioExtractor.kt` | Lossless MP4 → M4A audio track copy |
| `audio/PcmDecoder.kt` | Decodes any supported file to 16-bit PCM (shared by waveform/trim/fingerprint) |
| `audio/AudioTrimmer.kt` | Range cut, fade-out, WAV writer |
| `audio/WaveformStore.kt` | Amplitude contour cache used by the scrubber |
| `audio/AudioFingerprint.kt` | Loudness fingerprint; `FingerprintMath` holds the pure logic |
| `audio/PlayerController.kt` | ExoPlayer queue, shuffle/repeat/speed/sleep timer |
| `audio/PlaybackService.kt` | MediaSession for notification, lock screen and Bluetooth |
| `storage/Exporter.kt` | MediaStore export to Music/Ringtones/Notifications/Alarms |
| `storage/BackupManager.kt` | Zip backup and merge-on-restore |
| `data/` | Room entities, DAOs, v1→v2 migration, repository |

## Notes and limits

- `minSdk 29` (Android 10+). Everything goes through `MediaStore`, so no storage permission is
  needed; setting a default ringtone needs the `WRITE_SETTINGS` toggle, and the app opens that
  settings page when it's missing.
- Only audio the phone can decode can be saved. TikTok serves AAC, which is copied losslessly;
  other containers are decoded to WAV only when you cut a ringtone.
- `tikwm.com` is a third-party fallback, used only when the direct page parse fails.
- Fingerprint dedupe is a loudness-contour heuristic: it catches identical audio, not a remix.
- Import progress survives backgrounding, not a forced stop of the app.
