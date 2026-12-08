# Sonicly independent frontend

This folder contains the independent React + Vite frontend. It connects directly to the Sonicly Supabase project and does not import the AppDeploy client.

## Local development

```sh
npm install
npm run dev
```

## Build

```sh
npm run build
```

## Hosting

The repository workflow `.github/workflows/sonicly-web.yml` builds this folder and deploys it to GitHub Pages. The repository owner must enable Pages once:

1. Open https://github.com/aryanghulamrasool148-web/Sonicly-Android/settings/pages
2. Under **Build and deployment**, choose **GitHub Actions** as the source.
3. The workflow can then publish the site at https://aryanghulamrasool148-web.github.io/Sonicly-Android/

## Backend

The frontend uses the Supabase project URL and public publishable key in `src/lib/supabase.ts`. The publishable key is intended for browser use; database access is protected by Row Level Security. Never put a service-role key in this frontend.

## Current scope

Implemented in this first independent shell: email/password auth, profile display-name editing, device-local audio import/playback, cloud playlist records, friend invite creation/redemption, friends list, private one-to-one text messages and realtime message refresh.

Still to port before replacing the existing Android build: full equalizer and audio effects, chapter/queue UX, groups, WebRTC call signalling and media permissions, media uploads, profile avatar/theme customisation, and the Android WebView URL switch. Do not point the current production APK here until those pieces are validated.
