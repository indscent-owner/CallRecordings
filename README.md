# Call Recordings

A small Android app that gives Samsung's built-in call recordings a proper home: a clean, searchable list with a play/pause button on every line.

## Features

- Lists every recording from `Internal storage/Recordings/Call`, newest first
- Grouped by month (e.g. *December 2026*)
- Each row shows the contact name, date, time and duration
- Play / pause button at the end of each row (only one recording plays at a time)
- Search by name or date
- Works fully offline: the app has no internet permission and nothing leaves the phone

## How it works

Samsung saves call recordings as `.m4a` files named like this:

```
Call Christelle Wifey_261201_200413.m4a
     └── contact ──┘  └yymmdd┘ └hhmmss┘
```

- **Name, date and time** are read from the file name. If a file doesn't match this pattern, the file's modified date is used instead.
- **Duration** is read from the audio file itself with `MediaMetadataRetriever`, then cached so the list loads quickly next time.
- **Playback** uses Android's `MediaPlayer`.
- **File access** needs the "All files access" permission, because recordings live in a shared folder that normal storage permissions can't read on modern Android. The app asks for it the first time it opens.

## Tech

- Kotlin, classic Android Views (RecyclerView, Material 3 theme)
- Min SDK 30 (Android 11), built for Android 16 and 17
- Gradle (Kotlin DSL), Android Gradle Plugin 8.7
- Built automatically with GitHub Actions

## Install

1. Open the **Releases** page of this repository.
2. Download `CallRecordings.apk` on your phone.
3. Install it (allow "install unknown apps" for your browser if asked).
4. Open the app and tap **Grant access**.

## Build it yourself

Every push to `main` triggers the workflow in `.github/workflows/build.yml`, which builds the APK and publishes it as a release.

To build locally you need JDK 17 and the Android SDK:

```
gradle assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`.

## Project layout

```
app/src/main/java/com/example/callrecordings/
  MainActivity.kt        list, search, permission, playback
  Recording.kt           file name parsing
  RecordingAdapter.kt    month headers and rows
app/src/main/res/        layouts, icons, theme
.github/workflows/       automatic APK build
```

## Notes

- Built for Samsung's call recorder. Other brands use different folders and file names, so they would need small changes in `MainActivity.kt` and `Recording.kt`.
- The app is signed with a debug key that is included in this repository, so it is fine for personal use but not for publishing to an app store.
