# Sonicly 3.0 reliability notes

## Local persistence
- The IndexedDB database `sonicly-local-audio-v1` is version 2.
- The `tracks` object store keeps imported local audio records, including browser Blob data where applicable.
- The `state` object store keeps a durable mirror of offline playlists, track edits, likes, listening history, lyrics, chapters, equalizer settings, appearance settings, device-library references, guest mode, and playback recovery data.
- Existing localStorage values are migrated into IndexedDB when the database is opened. localStorage remains a compatibility layer and fallback.
- Android MediaStore-scanned songs remain in the phone's media library; Sonicly stores their references, not duplicate copies of those files.

## Restart recovery
- When Android backgrounds the app, Sonicly checkpoints the current local/device track and playback position.
- On restart, the app restores the local track selection and position in a paused state. The listener can press Play to resume.
- The Android back button closes open panels first, returns to Home from other sections, and exits the activity from Home.

## Offline behavior
- Local/device tracks, offline playlists, saved lyrics and chapters, likes, listening history, equalizer presets, and appearance settings are stored locally.
- Account, cloud sync, discovery, friend chat, invitations, and calls require a network connection.
- Online tracks are available offline only when downloaded from an explicitly supported/licensed source.

## Android identity and distribution
- Sonicly 3.0 uses application ID `com.sonicly.three` and display name `Sonicly 3.0`.
- Original Sonicly retains application ID `com.sonicly.app`; the two packages can be installed side by side.
- The `Sonicly 3.0 Android CI` workflow is configured to build a debug APK and publish it as the `Sonicly-3.0-APK` workflow artifact; the latest workflow run still needs verification.

## Release verification still required
- CI must pass on the latest `sonicly-3.0` commit.
- Device checks on the target Android phone are intentionally deferred until all feature groups are implemented.
- TURN relay and native push credentials are still required before calls can be described as dependable across restrictive networks or when the app is closed.
