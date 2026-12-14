# Roam for Android

A fully native Android app (Kotlin, Jetpack Compose, Media3) for the [roam](https://github.com/jpvaneerde/roam) music server. It talks to the existing roam API; nothing changes on the server.

## What it does

- Sign in with email and password, register with an invite code, or sign in with single sign-on (Microsoft etc.)
- Home, albums, artists, songs, genres, search, saved views, library picker
- Album and artist pages, lyrics, ratings, "play next", "add to queue", radio
- Real background playback with lock-screen and notification controls (Media3 session service), gapless queue, shuffle, repeat, sleep timer, quality per Wi-Fi / mobile, queue that follows you between devices
- Mixes: presets, builder with preview and reasons, save, save to Plex (admins)
- Play on a JPlayer, and control it from the phone
- Jams: start, join, listen along, add songs, move/skip/remove, send to a JPlayer
- Settings (look, quality, lyrics, sharing) and a compact Admin (people, invites, features, Plex address, logo words)

## Not (yet) in the app

- Google Cast
- Plex PIN sign-in, OIDC client setup and a few site options: use the web admin
- Downloads
- Drag to reorder the queue (up/down buttons instead)
- Google single sign-on: Google refuses embedded WebViews. Microsoft works. Fixing Google needs a small server change (an app redirect)

## Build

Open the folder in Android Studio (Ladybug or newer, JDK 17) and run `app`. Or:

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

Debug builds allow plain `http://` servers (for a LAN address); release builds need `https://`.

On first start, enter your roam address, for example `https://roam.jplay.cloud`.

## Layout

```
app/src/main/java/cloud/jplay/roam/
  data/     API client, cookie jar, models, session, live (SSE) feed
  player/   ExoPlayer wrapper, media service, JPlayer remote, jams
  ui/       theme, shared components, screens, navigation
```

The session is roam's own cookie; stream and cover URLs are authenticated by the same cookie jar, so no tokens are stored in URLs.

## Status

Written without a build environment. Expect some first-compile fixes.
