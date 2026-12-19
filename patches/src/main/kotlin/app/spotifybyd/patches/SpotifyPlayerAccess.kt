package app.spotifybyd.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

// Spotify's player (SpotifyMediaBrowserService) answers only apps on its own list, checked by package name and
// signing certificate, each with the setup Spotify keeps for it (Waze, the Google app, Android Auto, ...).
// A patch lets one of our apps in as an app on that list: onGetRoot first passes the calling package through the
// extension's callerName(package, uid), which renames our app (checked by the calling app's user id) to the listed
// one, and the caller check onGetRoot calls first accepts it through the extension's trusted(uid, package).
// Used by "Assistant autoplay" and "Live card: Now playing support" (from the Maps patches, where they were until
// 1.2.9). Spotify's onGetRoot is OnGetRootFingerprint (InstrumentClusterPatch.kt), which lets Spotify itself in the
// same way.

/**
 * Lets Spotify see [packages] (Android 11+ package visibility; Spotify's manifest lists only a few apps). The checks
 * above look up the calling app by its user id, which finds nothing for an app Spotify can't see.
 */
internal fun spotifySees(vararg packages: String) = resourceXml("AndroidManifest.xml").use { manifest ->
    val queries = manifest.elements("queries").firstOrNull() ?: manifest.root.appendChild("queries")
    for (p in packages) {
        if (queries.children("package").none { it.attribute("android:name") == p }) {
            queries.appendChild("package") { setAttribute("android:name", p) }
        }
    }
}

/**
 * Lets the app [extensionClass] recognizes connect to Spotify's player: its callerName(String, int) String at the
 * start of onGetRoot, its trusted(int, String) boolean at the start of the caller check. [patchName] for errors.
 */
internal fun allowSpotifyCaller(root: MutableMethod, extensionClass: String, patchName: String) {
    if (root.parameterTypes.size < 2 || root.parameterTypes[0].toString() != "Ljava/lang/String;" ||
        root.parameterTypes[1].toString() != "I" || AccessFlags.STATIC.isSet(root.accessFlags)
    ) {
        throw PatchException("$patchName: unexpected Spotify onGetRoot $root")
    }
    fun isCheck(ref: MethodReference) = ref.definingClass == root.definingClass && ref.returnType == "Z" &&
        ref.parameterTypes.map(CharSequence::toString) == listOf("I", "Ljava/lang/String;")
    val check = root.instructions.firstNotNullOfOrNull { ins ->
        val ref = (ins as? ReferenceInstruction)?.reference as? MethodReference
        ref?.takeIf { ins.opcode == Opcode.INVOKE_VIRTUAL && isCheck(it) }
    } ?: throw PatchException("$patchName: no caller check in Spotify's $root")

    root.addInstructions(
        0,
        """
            invoke-static { p1, p2 }, $extensionClass->callerName(Ljava/lang/String;I)Ljava/lang/String;
            move-result-object p1
        """,
    )
    mutableClassDefBy(check.definingClass).methods.single { it.name == check.name && isCheck(it) }.apply {
        addInstructionsAtControlFlowLabel(
            0,
            """
                invoke-static { p1, p2 }, $extensionClass->trusted(ILjava/lang/String;)Z
                move-result t0
                if-eqz t0, :check
                return t0
            """,
            ExternalLabel("check", getInstruction(0)),
        )
    }
}
