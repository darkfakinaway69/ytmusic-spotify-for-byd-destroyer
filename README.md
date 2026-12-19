# Spotify for BYD Destroyer

[Morphe](https://morphe.software) patches for **Spotify** on **BYD head units** (DiLink).

## Install

1. In Morphe Manager, add this patch source: `https://github.com/darkfakinaway69/spotify-for-byd-destroyer`
2. Get Spotify **9.2.14.22** as an APKM from APKMirror.
3. Patch it with the patches below. Everything is chosen in the patches' options.
4. **Live card: Now playing support** needs Maps patched with **Live card: Now playing** from
   [google-maps-automotive-for-byd-destroyer](https://github.com/darkfakinaway69/google-maps-automotive-for-byd-destroyer).
   That source still offers **Assistant autoplay** and **Live card: Now playing support** for Spotify too: pick each
   one from only one source.

## Patches

| Patch | What it does |
|---|---|
| Package name | Renames Spotify so it installs next to another one (such as the car's own): `com.spotify.music.morphe` by default, as Morphe's Clone app. Use this or Clone app, not both. |
| Sign-in on head units | **Experimental.** Turns off sign-in steps that can't work on a head unit without Google Play services or in a patched Spotify: reCAPTCHA, Credential Manager, passkeys and saved sign-ins. |
| Song on the BYD instrument cluster | Shows the song, play / pause and its progress on the BYD instrument cluster. |
| Player location | Puts the player and its side panel on the left (default, for left-hand-drive cars) or the right. |
| Assistant autoplay | Lets the BYD Destroyer Assistant play songs in the background, with no Spotify screen. |
| Live card: Now playing support | Shows Spotify's song and lyrics on Maps' Live card. |

How each patch works: [docs/DETAILS.md](docs/DETAILS.md).

## App version

| App | Package | Version | Android |
|---|---|---|---|
| Spotify | `com.spotify.music` | **9.2.14.22** (APKM) | 7.0 or newer |

## Notes

1. Signing in and playing worked in a car with these patches (Clone app instead of Package name).
2. To update, patch again with the same package name: it installs over the old one and you stay signed in.

## Thanks

- [BYD Multi Patcher](https://github.com/AR-D-R/BYD-Multi-Patcher) by AR-D-R (MIT): the instrument cluster relay and
  the left-hand player.
- [Morphe](https://github.com/MorpheApp/morphe-patches): Package name is its Clone app for Spotify.

## License

GPLv3: see [LICENSE](LICENSE) and [NOTICE](NOTICE). The code ported from BYD Multi Patcher keeps its MIT notice (in
NOTICE), and Package name keeps Morphe's notice in its file.
