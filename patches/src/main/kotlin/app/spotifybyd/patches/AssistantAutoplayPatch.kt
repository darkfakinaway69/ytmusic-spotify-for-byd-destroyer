package app.spotifybyd.patches

import app.morphe.patcher.patch.patch

// Assistant autoplay (Spotify): Spotify's player accepts the BYD Destroyer Assistant as the Google app (Google
// Assistant), so the assistant plays songs in the background with no Spotify screen (SpotifyPlayerAccess.kt; the
// extension's SpotifyAutoplay). YouTube Music's "Assistant autoplay" stays in google-maps-automotive-for-byd-destroyer.

// The BYD Destroyer Assistant looks this class up in Spotify to know it has the patch: keep its name.
private const val EXTENSION_CLASS = "Lapp/mapsvoice/extension/assistant/SpotifyAutoplay;"

@Suppress("unused")
val assistantAutoplayPatch = patch(
    name = "Assistant autoplay",
    description = "Lets the BYD Destroyer Assistant play songs in the background, like Google Assistant (no Spotify " +
        "screen).",
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)
    extendWith(EXTENSION)

    execute {
        allowSpotifyCaller(OnGetRootFingerprint.method, EXTENSION_CLASS, "Assistant autoplay")
        spotifySees("com.overlay.byd.destroyer.assistant")
    }
}
