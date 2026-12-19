# Changelog

## 1.1.0

### New

- **Assistant autoplay** and **Live card: Now playing support** for Spotify, from google-maps-automotive-for-byd-destroyer (1.2.9), so Spotify can be patched from this source alone. They work the same. google-maps-automotive-for-byd-destroyer still offers them for now: pick each one from only one source.

## 1.0.2

### Changed

- **Package name:** `app.morphe.spotify.music` is one of the choices too. Names starting with `com.spotify.` or `app.morphe.spotify.` are found by Maps' Live card (1.2.9 or newer) and the BYD Destroyer Assistant.

## 1.0.1

### Changed

- Shorter patch descriptions and README. The credits (Thanks and NOTICE) are unchanged.

## 1.0.0

### New

The Spotify patches move here from google-maps-automotive-for-byd-destroyer (where they were in 1.2.0–1.2.2), for
Spotify 9.2.14.22:

- **Package name:** renames Spotify so it installs next to another one, as Morphe's Clone app (`com.spotify.music.morphe` by default).
- **Sign-in on head units** (experimental): turns off reCAPTCHA and Google sign-in services, which can't work on a head unit.
- **Song on the BYD instrument cluster:** the song, play / pause and its progress on the cluster.
- **Player location:** the player and its side panel on the left (default) or the right.

**Live card: Now playing support** and **Assistant autoplay** stay in google-maps-automotive-for-byd-destroyer.
