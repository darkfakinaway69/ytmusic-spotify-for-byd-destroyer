package app.spotifybyd.patches.ytmcar

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

// YouTube Music for Android Automotive (the CAR_RELEASE build, Android 12L+) on BYD head units: "MicroG-RE support"
// and "Android 10 support", ported from google-maps-automotive-for-byd-destroyer's patches of the same names for
// Google Maps Automotive. Shared helpers of the two.

internal const val YTM_PACKAGE = "com.google.android.apps.youtube.music"

/** The default new package: next to the phone YouTube Music Morphe makes (app.morphe.android.apps.youtube.music). */
internal const val PATCHED_YTM_CAR_PACKAGE = "app.morphe.android.apps.youtube.music.automotive"

/** Runtime side of MicroG-RE support (the main extension). */
internal const val YTM_CAR_SUPPORT = "Lapp/spotifybyd/extension/ytmcar/YtmCarSupport;"

/**
 * YouTube Music (Android Automotive): 9.50.21-CAR_RELEASE (APK, 64-bit ARM only, Android 11+) and 9.29.23-CAR_RELEASE
 * (APKMirror's APKM, 32-bit ARM, Android 12L+). Same package as the phone app, which the other YouTube Music patches
 * here are for. The two builds are signed with different Google certificates.
 */
internal val COMPATIBILITY_YOUTUBE_MUSIC_CAR = Compatibility(
    name = "YouTube Music (Android Automotive)",
    packageName = YTM_PACKAGE,
    apkFileType = ApkFileType.APKM,
    appIconColor = 0xFF0000,
    signatures = setOf(
        "6a2f65ec694a6a632acdcb5080912a565f903d4b8d83f0eb8e44fbdf2660d8e1",
        "a0e1390655cbdc4a77fc0e509fbc0e806ba44f93c52d6362c2ec17bf97c46797",
    ),
    targets = listOf(
        AppTarget(version = "9.50.21-CAR_RELEASE", minSdk = 30),
        AppTarget(version = "9.29.23-CAR_RELEASE", minSdk = 32),
    ),
)

/** Code of any patch bundle's extension, which these patches leave alone. */
internal fun isExtensionCode(type: String) = type.startsWith("Lapp/spotifybyd/") ||
    type.startsWith("Lapp/mapsvoice/") || type.startsWith("Lapp/morphe/extension/")

/** Framework classes (and the Android 10 stand-ins for them), not app code. */
internal fun isFramework(type: String) = type.startsWith("Landroid/") || type.startsWith("Ljava/") ||
    type.startsWith("Ljavax/") || type.startsWith("Ldalvik/")

/** YouTube Music's own code: everything but framework classes and extensions. */
internal fun isAppCode(type: String) = !isFramework(type) && !isExtensionCode(type)

internal fun Instruction.methodRef(): MethodReference? = (this as? ReferenceInstruction)?.reference as? MethodReference
internal fun Instruction.fieldRef(): FieldReference? = (this as? ReferenceInstruction)?.reference as? FieldReference
internal fun Instruction.stringRef(): String? = ((this as? ReferenceInstruction)?.reference as? StringReference)?.string

internal fun Instruction.registerList(): List<Int> = when (this) {
    is FiveRegisterInstruction -> listOf(registerC, registerD, registerE, registerF, registerG).take(registerCount)
    is RegisterRangeInstruction -> (startRegister until startRegister + registerCount).toList()
    else -> emptyList()
}

/** The mutable copy of [method] of [classDef]. */
internal fun mutable(classDef: ClassDef, method: Method): MutableMethod =
    mutableClassDefBy(classDef.type).methods.first {
        it.name == method.name && it.returnType == method.returnType &&
            it.parameterTypes.map(CharSequence::toString) == method.parameterTypes.map(CharSequence::toString)
    }

/** The app's methods (outside extensions) with an instruction matching [predicate]. */
internal fun appMethodsWhere(predicate: (Instruction) -> Boolean): List<Pair<ClassDef, Method>> {
    val found = mutableListOf<Pair<ClassDef, Method>>()
    classDefForEach { classDef ->
        if (!isAppCode(classDef.type)) return@classDefForEach
        classDef.methods.forEach { method ->
            if (method.implementation?.instructions?.any(predicate) == true) found += classDef to method
        }
    }
    return found
}
