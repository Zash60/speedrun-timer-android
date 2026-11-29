# Changelog

Notable changes, newest first. The original app's history up to 4.25 is in the git log.

## 4.26

### Storage and migration

- Persistence moved from Realm to Room. The old Realm file is read once on the first launch
  after the update and the app moves on to the Room database.
- Room schema is versioned and migrated (see `data/AppDatabase.kt`).

### Interface

- The screens were moved to ViewBinding, and the settings to AndroidX Preference.
- The floating timer read its appearance from shared static state; it now owns it per
  instance.
- Showing tenths of a second is honoured again after a reset, instead of coming back on.
- The startup touch guard on the overlay actually guards now: it drops the tap that launched
  the timer instead of never firing.
- Walking the splits no longer pokes a list iterator backwards and forwards; the timer tracks
  the index, so a delta can't be drawn against the wrong split.

### LiveSplit

- Importing a `.lss` file reuses the category it names instead of creating a second copy each
  time. Categories an older import already duplicated are folded back into one.
- Starting an import from any screen refreshes the list you are looking at, not just the
  games list.
- A multi-selection in the splits or categories list survives leaving the app and coming back.

### Removed

- splits.io support. speedrun.com remains the one leaderboard source.