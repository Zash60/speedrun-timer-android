# Speedrun Timer for Android

A fork of [Ron Madlal's speedrun-timer-android](https://github.com/rmadlal/speedrun-timer-android).
The original app is his work; this fork carries the modernization and fixes listed in the
changelog.

A floating timer for speedrunning mobile games, for when you don't have a PC around you and
want to run on the go. It manages your games, categories and splits, looks up
[speedrun.com](https://www.speedrun.com) leaderboards, and imports and exports LiveSplit
`.lss` files.

## Screenshots

Games list | Categories
---|---
![Games list](img/games-list.png) | ![Categories](img/categories.png)

Splits | Timer overlay
---|---
![Splits](img/splits.png) | ![Timer overlay](img/timer-overlay.png)

## What's in it

- A floating timer that draws over your game: tap to start and split, long-press to reset,
  drag to move. Split deltas are coloured against your personal best or best segments.
- Games, categories and splits with per-split pictures and a sum-of-best-segments readout.
- speedrun.com game and category lookup, with the site's subcategory variables.
- LiveSplit `.lss` import and export, including the attempt history.

## Stack

- Kotlin 2.2, AGP 8.13, Gradle 8.14, JDK 17. `compileSdk`/`targetSdk` 36, `minSdk` 23.
- Views and ViewBinding with Material components. No Compose.
- [Room](https://developer.android.com/training/data-storage/room) over KSP for storage.
  Versions up to 4.25 used Realm; that database is read once on the first launch after the
  update and then left behind — see `LegacyDataImporter`.
- Retrofit and Gson for the speedrun.com API.
- Coroutines throughout; the repository (`data/GameRepository.kt`) is the single entry point
  and every operation is main-safe.

## Building

```
./gradlew assembleDebug
./gradlew test
```

The debug APK lands in `app/build/outputs/apk/debug/`. You need JDK 17 and an Android SDK with
platform 36 and build-tools 37.0.0; point `local.properties` at it. See CONTRIBUTING.md for
details.

## Layout

Single module, `:app`. The pieces worth knowing first:

```
data/        Room database, DAOs, GameRepository, the Realm->Room import
lss/         LiveSplit .lss reading and writing
web/         speedrun.com client
TimerService.kt / Chronometer.kt   the floating timer
fragments/   games, categories, splits, settings
```

## License

None has been declared, by the original project or this fork.