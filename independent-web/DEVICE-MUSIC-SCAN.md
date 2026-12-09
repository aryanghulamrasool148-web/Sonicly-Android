# Sonicly Offline Music

The Android app uses Android MediaStore through `@odion-cloud/capacitor-mediastore` to discover audio already indexed on the device. Offline mode requests audio-library permission once, scans internal and external storage, and plays the returned content URI directly. It does not copy files into the app database or upload them to Supabase. Online features continue to use the existing cloud-backed library.

The Android CI install command uses legacy peer-dependency resolution because the published MediaStore plugin declares a Capacitor 6 peer range while Sonicly is on Capacitor 7.
