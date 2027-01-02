package app.spotifybyd.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference

// Google's library inside Spotify (GoogleApiAvailability) posts "… won't work without Google Play services" each time
// Spotify asks for a Google service the head unit doesn't have. One method makes and posts that notification, and
// everything that wants it goes through there: it now returns at once. Spotify itself still gets the same answer
// ("not available"), and its other notifications are made elsewhere.
//
// The method is known by the text it logs first, which Google's library has in both Spotify versions.

private const val NAME = "Hide Google Play services notification"
private const val LOGGED = "GMS core API Availability. ConnectionResult="
private const val CHANNEL = "com.google.android.gms.availability"

private fun Method.postsNotification(): Boolean {
    if (returnType != "V" || parameterTypes.firstOrNull()?.toString() != "Landroid/content/Context;") return false
    val code = implementation?.instructions ?: return false
    val texts = code.mapNotNull { ((it as? ReferenceInstruction)?.reference as? StringReference)?.string }
    return CHANNEL in texts && texts.any { it.startsWith(LOGGED) }
}

@Suppress("unused")
val playServicesNotificationPatch = patch(
    name = NAME,
    description = "Turns off the notification that Spotify won't work without Google Play services, which comes back " +
        "again and again on a head unit without them.",
) {
    compatibleWith(COMPATIBILITY_SPOTIFY)

    execute {
        val found = mutableListOf<String>()
        classDefForEach { c -> if (c.methods.any { it.postsNotification() }) found += c.type }
        if (found.isEmpty()) throw PatchException("$NAME: the notification was not found")
        for (type in found) {
            mutableClassDefBy(type).methods.filter { it.postsNotification() }
                .forEach { it.addInstruction(0, "return-void") }
        }
    }
}
