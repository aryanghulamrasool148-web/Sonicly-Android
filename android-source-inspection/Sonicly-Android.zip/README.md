# Sonicly Android starter

This is a **native Android starter project** intended to be uploaded to a GitHub repository and built with GitHub Actions.

## Important scope note
This is not yet a full native port of the Sonicly web app. It demonstrates:
- Native Android foreground audio playback using AndroidX Media3 / ExoPlayer
- A persistent playback notification
- Notification actions for play/pause, 10-second seek, and chapter back/forward
- A GitHub Actions workflow that builds a debug APK

The chapter actions currently use fixed 30-second chapter intervals as a starter. Playlists, online search, Google login, friends, and messaging from the web app are not included in this starter.

## Build using GitHub from a phone
1. Sign in to GitHub in your phone browser.
2. Create a new repository named `Sonicly-Android`.
3. Upload the **contents** of this ZIP (not the ZIP file itself) to the repository.
4. Open the repository's **Actions** tab.
5. Select **Build Sonicly APK**, then tap **Run workflow** (or wait for the first push build).
6. Open the completed workflow run and download the `Sonicly-debug-apk` artifact.
7. Extract the downloaded artifact ZIP and install `app-debug.apk` on your Android phone. You may need to allow installs from your browser/files app.

## Notes
- The debug APK is for testing, not Play Store release.
- Android 13+ requires notification permission.
- Playback requires a direct HTTPS audio file/stream URL. Many music websites do not expose direct audio URLs.
- The project may need dependency or Android SDK adjustments as Android tooling evolves.
