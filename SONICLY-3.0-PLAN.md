# Sonicly 3.0 — separate Android app

- Display name: Sonicly 3.0
- Android application ID: `com.sonicly.three` (separate from the original `com.sonicly.app`)
- Deep-link callback: `sonicly3://auth/callback`
- Build branch: `sonicly-3.0`

The original `sonicly-native-rebuild` branch and original app identity are not changed by this work. The new branch is a copy-on-branch so the original can continue to receive independent fixes.

## Supabase OAuth setup required
Add `sonicly3://auth/callback` to the Supabase project's allowed redirect URLs before testing native Google sign-in in Sonicly 3.0. Keep the existing `sonicly://auth/callback` entry for the original Sonicly app.

## Current implementation status
This branch starts from the existing Sonicly feature set. The separate package identity, display name, web icon, Android launcher icon generation, and unique OAuth callback are the first isolation changes. The full Sonicly 3.0 feature plan still needs to be implemented and tested in stages; a successful APK build alone does not prove every planned feature works.
