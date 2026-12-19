# How the patches work

All for Spotify **9.2.14.22** (`com.spotify.music`, APKMirror's APKM). Everything is chosen in Morphe Manager when
patching; to change something, patch Spotify again with the same package name (it installs over the old one, and you
stay signed in).

## Package name

Morphe's own **Clone app** for this Spotify, so Clone app isn't needed: the same renaming, the same default
(`.morphe` appended: `com.spotify.music.morphe`) and the same options. **Update permissions** (on) renames the app's
own permissions, and **Update providers** (on) its content provider names (also those set in its strings), so it
installs next to another Spotify. It runs last, after the other patches. Start the name with `com.spotify.` or
`app.morphe.spotify.` (choices: `com.spotify.music.morphe`, `com.spotify.musia`, `app.morphe.spotify.music`) so Maps'
Live card and the BYD Destroyer Assistant find it. Use it or Clone app, not both.

## Sign-in on head units (experimental)

Spotify decides how sign-in works from its remote configuration (`android-feature-login:…`), read by name. A head unit
has no Google Play services, and a patched (re-signed, maybe renamed) Spotify is not the app Google's reCAPTCHA and
Credential Manager know, so those steps can fail or never answer. After Spotify reads each of these settings, the
patch replaces its value:

- **No reCAPTCHA** (option, on): `enable_recaptcha_sdk`, `_sdk_v2`, `_email_login`, `_email_otp_login`,
  `_google_login`, `_magiclink_login`, `_magiclink_generation` off; `enable_recaptcha_non_blocking_all_auth` on.
- **No Google sign-in services** (option, on): `disable_credential_manager` on; `enable_credential_manager_google_sign_in`,
  `enable_passkeys_authentication`, `enable_restore_credentials_retrieval` and `_enrollment` off.

BYD Multi Patcher fixed sign-in for Spotify 9.1.78 the same way, by changing one sign-in setting (email codes). Spotify
may still refuse a sign-in on its servers; this can't be known before trying it.

## Song on the BYD instrument cluster

When Spotify's main process starts, `ClusterRelay` connects to
Spotify's own player (`SpotifyMediaBrowserService`), follows its media session and sends the title, the state (play,
pause, stop) and the progress (0–100 %) to BYD's `BYDAutoInstrumentDevice`, with Spotify as the music source (18),
as BYD's own Spotify did. Spotify's player lets in only the apps on its list; the patch lets Spotify itself in too
(under its original name, `com.spotify.music`, also when cloned). The BYD instrument permissions are added to the
manifest. On a head unit without BYD's instrument API, nothing
happens. Logcat tag `SpotifyBydCluster`. (Ported from BYD Multi Patcher; see NOTICE.)

## Player location

Chosen in the patch's **Location** option. On **Left** (the
default), on Spotify's large-screen layout (`large_main.xml`) the empty placeholder `display_cutout_placeholder_start`
becomes `PlayerLocation`. Before every frame it mirrors Spotify's main layout left to right and mirrors each of its
panels back around its own centre: the player moves to the left while everything still reads left to right, and
Spotify's own animations are unchanged. On **Right**, Spotify's own layout is left as it is. (Ported from BYD Multi Patcher; see
NOTICE.)

## Assistant autoplay

Spotify's player (`SpotifyMediaBrowserService`) lets in only the apps on its own list, each checked by package name
and signing certificate. At the start of its `onGetRoot`, `SpotifyAutoplay.callerName` answers the BYD Destroyer
Assistant (`com.overlay.byd.destroyer.assistant`, checked by the calling app's user id) as the Google app (Google
Assistant), and the caller check accepts it (`SpotifyAutoplay.trusted`). The assistant then plays songs in the
background (play from search / URI) with no Spotify screen. Spotify is also allowed to see the assistant (Android 11+
package visibility). The class keeps its old name, `app.mapsvoice.extension.assistant.SpotifyAutoplay`: the assistant
looks it up to know the patch is there. Logcat tag `AssistantAutoplay`.

## Live card: Now playing support

For **Live card: Now playing** in Maps (google-maps-automotive-for-byd-destroyer). The same way as Assistant autoplay,
a patched Maps (`*.android.apps.maps`, `*.android.apps.maps.automotive` or Google's own name) is let into Spotify's
player as Waze, a navigation app on Spotify 9.2's list (it has no Google Maps). Lyrics: once Maps has connected,
`SpotifyLyrics` asks Spotify's own lyrics service (`color-lyrics/v3/track/{trackId}`, made the way Spotify makes it)
for the song playing and puts the lines and the line being sung into the extras of Spotify's media session, under the
`app.mapsvoice.nowplaying.*` keys Maps reads. Logcat tag `MapsNowPlaying`.

Both patches were in google-maps-automotive-for-byd-destroyer until its 1.2.9 (still there for now).

All the Spotify settings are chosen in Morphe Manager when patching; to change one, patch Spotify again.

## Code layout (developer)

- Patches: `patches/src/main/kotlin/app/spotifybyd/patches/`.
- The code they add to Spotify: `extensions/extension/src/main/java/app/spotifybyd/extension/` (`cluster/`: Song on
  the BYD instrument cluster, `layout/`: Player location, `livecard/`: Live card: Now playing support), and
  `extensions/extension/src/main/java/app/mapsvoice/extension/assistant/SpotifyAutoplay.java` (Assistant autoplay;
  old package kept, see above). Sign-in on head units and Package name add no code.
