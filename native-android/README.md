# Sonicly Native Android Preview

This is a separate native Android project. It does not load the web app or AppDeploy in a WebView.

## Current milestone
- Native Android activity and music library UI
- Scans local audio using Android MediaStore
- Requests the Android audio-library permission
- Starts a Media3 ExoPlayer foreground playback service
- Playback notification with play/pause and stop controls

## Build
GitHub Actions workflow: **Build Sonicly Native Android**. Download the `Sonicly-Native-APK` artifact from a successful run.

This is an early native foundation, not yet the full Sonicly feature set. Friends, chat, AI, online auth, playlists, equalizer, and incoming-call push signalling are still to be implemented.
