package app.spotifybyd.patches.ytmcar

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.replaceStrings
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.string
import app.morphe.patcher.xml.XmlElement
import java.util.logging.Logger

// YouTube Music (Android Automotive) on a head unit without Google Play services, using MicroG-RE (ReVanced GmsCore)
// instead. Ported from google-maps-automotive-for-byd-destroyer's "MicroG-RE support" for Google Maps Automotive.
//
// - The app is renamed (app.morphe.android.apps.youtube.music.automotive by default), with every name Android keeps per
//   app: its own permissions, its content provider names (also the two the code names: file provider and album art).
// - Every name of Play services it uses (permissions, intent actions, providers, the "com.google" account type) gets
//   MicroG-RE's ("app.revanced" for "com.google").
// - Play services availability checks pass; the manifest tells MicroG-RE the original app and YouTube Music's
//   signature (as Morphe's own YouTube Music patch does).
// - The car build has no app icon (Android Automotive's own media screen shows it): its sign-in screen gets one, named
//   "YouTube Music sign-in", and says so when MicroG-RE is missing or turned off.

private const val MICROG = "app.revanced.android.gms"
private const val VENDOR = "app.revanced"
private const val GMS_PACKAGE = "com.google.android.gms"

/** SHA-1 of YouTube Music's certificate, the one MicroG-RE presents for it (as in Morphe's YouTube Music patch). */
private const val YTM_SIGNATURE_SHA1 = "afb0fed5eeaebdd86f56a97742f4b6b33ef59875"

private const val AUTOMOTIVE_FEATURE = "android.hardware.type.automotive"
private const val GMS_VERSION_METADATA = "com.google.android.gms.version"
private const val PLAY_SERVICES_MISSING = "Google Play Services not available"
private const val SIGN_IN_ACTIVITY = "com.google.android.apps.youtube.music.mediabrowser.car.AutomotiveSignInActivity"

private val logger = Logger.getLogger("app.spotifybyd.patches.ytmcar.MicroGSupportPatch")

private val permissionTags = setOf("permission", "permission-group", "permission-tree")
private val permissionUseTags = permissionTags + setOf("uses-permission", "uses-permission-sdk-23")
private val permissionAttributes = setOf(
    "android:permission", "android:readPermission", "android:writePermission", "android:permissionGroup",
)

private fun toMicroG(name: String) = VENDOR + name.removePrefix("com.google")

private val packageNameOption = stringOption(
    key = "packageName",
    default = PATCHED_YTM_CAR_PACKAGE,
    values = mapOf(
        "$PATCHED_YTM_CAR_PACKAGE (default, next to phone YouTube Music)" to PATCHED_YTM_CAR_PACKAGE,
        "app.morphe.android.apps.youtube.music (replaces Morphe's phone YouTube Music)" to
            "app.morphe.android.apps.youtube.music",
        "$YTM_PACKAGE (original)" to YTM_PACKAGE,
    ),
    title = "Package name",
    description = "The default installs next to stock and Morphe-patched phone YouTube Music. " +
        "app.morphe.android.apps.youtube.music replaces Morphe's phone YouTube Music: uninstall that first (its " +
        "version is higher). The original name replaces Google's YouTube Music; uninstall it first.",
    required = true,
) { it != null && Regex("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+").matches(it.trim()) }

private var targetPackage = PATCHED_YTM_CAR_PACKAGE

@Suppress("unused")
val ytmCarMicroGSupportPatch = patch(
    name = "MicroG-RE support",
    description = "Lets YouTube Music (Android Automotive) run without Google Play services, using MicroG-RE " +
        "(app.revanced.android.gms) for sign-in. Renames the app ($PATCHED_YTM_CAR_PACKAGE by default) and gives its " +
        "sign-in screen an app icon. MicroG-RE must be installed.",
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC_CAR)
    extendWith("extensions/extension.mpe")
    packageNameOption()

    execute {
        targetPackage = packageNameOption.value!!.trim()
        val authorities = patchManifest()
        val strings = rewriteStrings(authorities)
        val checks = passAvailabilityChecks()
        hookMicroGCheck()
        logger.info("MicroG-RE support: $targetPackage; $strings code strings; $checks availability checks")
    }
}

// ---- Manifest ----

private fun patchManifest(): Map<String, String> = resourceXml("AndroidManifest.xml").use { xml ->
    val root = xml.root
    val packageName = root.attribute("package")
    if (packageName != YTM_PACKAGE) throw PatchException("Expected $YTM_PACKAGE, found $packageName")
    if (xml.elements("uses-feature").none { it.attribute("android:name") == AUTOMOTIVE_FEATURE }) {
        throw PatchException("This is phone YouTube Music: use YouTube Music (Android Automotive)")
    }
    val all = mutableListOf<XmlElement>()
    val inQueries = mutableSetOf<XmlElement>()
    fun collect(element: XmlElement, queries: Boolean) {
        all += element
        if (queries) inQueries += element
        element.children.forEach { collect(it, queries || element.tag == "queries") }
    }
    collect(root, false)

    root.setAttribute("package", targetPackage)
    listOf("android:sharedUserId", "android:sharedUserMaxSdkVersion", "android:sharedUserLabel").forEach {
        if (root.hasAttribute(it)) root.removeAttribute(it)
    }

    val ownPermissions = all.filter { it.tag in permissionTags }
        .mapNotNull { it.attribute("android:name") }
        .filter { it.startsWith("$YTM_PACKAGE.") }
        .associateWith { targetPackage + it.removePrefix(YTM_PACKAGE) }
    val authorities = linkedMapOf<String, String>()
    var renamed = 0
    for (element in all) {
        if (element in inQueries) continue   // other apps' names (androidx.car.app.connection)
        for (attribute in element.attributeNames.toList()) {
            val value = element.attribute(attribute) ?: continue
            val new = when {
                attribute == "android:authorities" -> value.split(';').joinToString(";") { name ->
                    val renamedName = when {
                        name.contains(YTM_PACKAGE) -> name.replace(YTM_PACKAGE, targetPackage)
                        targetPackage == YTM_PACKAGE -> name
                        else -> "$targetPackage.$name"
                    }
                    authorities[name] = renamedName
                    renamedName
                }

                (attribute == "android:process" || attribute == "android:taskAffinity") &&
                    (value == YTM_PACKAGE || value.startsWith("$YTM_PACKAGE:") || value.startsWith("$YTM_PACKAGE.")) ->
                    targetPackage + value.removePrefix(YTM_PACKAGE)

                (attribute == "android:name" && element.tag in permissionUseTags) || attribute in permissionAttributes ->
                    ownPermissions[value] ?: microGName(value)

                attribute == "android:name" && element.tag == "action" -> microGName(value)
                else -> value
            }
            if (new != value) {
                element.setAttribute(attribute, new)
                renamed++
            }
        }
    }

    // Android 11+ shows an app only the packages it declares.
    val queries = xml.elements("queries").firstOrNull() ?: root.insertChild(0, "queries") {}
    if (queries.children("package").none { it.attribute("android:name") == MICROG }) {
        queries.appendChild("package") { setAttribute("android:name", MICROG) }
    }
    // Who the app really is, so MicroG-RE signs in and answers as YouTube Music.
    val application = xml.elements("application").single()
    fun metaData(name: String, value: String) {
        val existing = application.children("meta-data").firstOrNull { it.attribute("android:name") == name }
        (existing ?: application.appendChild("meta-data") {}).apply {
            setAttribute("android:name", name)
            setAttribute("android:value", value)
        }
    }
    metaData("$MICROG.SPOOFED_PACKAGE_NAME", YTM_PACKAGE)
    metaData("$MICROG.SPOOFED_PACKAGE_SIGNATURE", YTM_SIGNATURE_SHA1)
    metaData("$VENDOR.MICROG_PACKAGE_NAME", MICROG)
    metaData("$MICROG.MICROG_PACKAGE_NAME", MICROG)

    // An app icon for the sign-in screen: the car build has none (Android Automotive's media screen shows it).
    val signIn = application.children("activity").firstOrNull { it.attribute("android:name") == SIGN_IN_ACTIVITY }
        ?: throw PatchException("No $SIGN_IN_ACTIVITY in the manifest")
    signIn.setAttribute("android:exported", "true")
    signIn.setAttribute("android:label", "YouTube Music sign-in")
    signIn.appendChild("intent-filter") {
        appendChild("action") { setAttribute("android:name", "android.intent.action.MAIN") }
        appendChild("category") { setAttribute("android:name", "android.intent.category.LAUNCHER") }
    }

    logger.info("Manifest: $renamed names; providers ${authorities.entries.joinToString { "${it.key} -> ${it.value}" }}")
    authorities
}

/** Play services' name for a permission or intent action, or [value] unchanged. */
private fun microGName(value: String): String = when {
    value.startsWith("com.google.android.c2dm.") -> toMicroG(value)
    value in gmsNames -> toMicroG(value)
    else -> value
}

private val gmsNames: Set<String> by lazy {
    (GMS_NAMES + GMS_AUTHORITIES + GMS_PACKAGE + listOf(
        "com.google.android.gms.auth.accounts",
        "com.google.android.gms.chimera",
        "com.google.android.gms.fonts",
        "com.google.android.gms.phenotype",
        "com.google.android.providers.gsf.permission.READ_GSERVICES",
    )).toSet()
}

// ---- Code strings ----

private fun rewriteStrings(authorities: Map<String, String>): Int {
    val exact = HashMap<String, String>()
    gmsNames.forEach { exact[it] = toMicroG(it) }
    exact["com.google"] = VENDOR   // the account type of MicroG-RE's Google accounts
    exact["subscribedfeeds"] = "$VENDOR.subscribedfeeds"
    // The app's own provider names (the code names the file provider: com.google.android.apps.youtube.music.fileprovider).
    authorities.forEach { (old, new) -> if (old != new) exact[old] = new }

    fun contentRoute(uri: String): String {
        val rest = uri.removePrefix("content://")
        val authority = rest.substringBefore('/')
        val new = authorities[authority] ?: when {
            authority in GMS_AUTHORITIES || authority == GMS_PACKAGE || authority.startsWith("$GMS_PACKAGE.") ||
                authority == "com.google.android.gsf.gservices" || authority == "com.google.settings" ->
                toMicroG(authority)

            authority == "subscribedfeeds" -> "$VENDOR.subscribedfeeds"
            else -> return uri
        }
        return "content://$new" + rest.removePrefix(authority)
    }

    fun transform(value: String): String = exact[value] ?: when {
        value.startsWith("com.google.android.c2dm.") -> toMicroG(value)
        value.startsWith("content://") -> contentRoute(value)
        else -> value
    }

    val filters = exact.keys.map { string(it) } + listOf(
        string("com.google.android.c2dm.", StringComparisonType.STARTS_WITH),
        string("content://", StringComparisonType.STARTS_WITH),
    )
    var changed = 0
    replaceStrings(filters) { method, _, value ->
        if (isExtensionCode(method.definingClass)) value else transform(value).also { if (it != value) changed++ }
    }
    return changed
}

// ---- Availability checks ----

private val contextInt = listOf("Landroid/content/Context;", "I")

private fun passAvailabilityChecks(): Int {
    // GooglePlayServicesUtil's check, which reads Play services' version from the manifest.
    val checks = appMethodsWhere { it.stringRef() == GMS_VERSION_METADATA }
        .filter { (_, m) -> m.returnType == "I" && m.parameterTypes.map(CharSequence::toString) == contextInt }
    // The "make sure Play services are available" check (throws when not), and GoogleApiAvailability's check it calls.
    val ensures = appMethodsWhere { it.stringRef() == PLAY_SERVICES_MISSING }
        .filter { (_, m) -> m.returnType == "V" && m.parameterTypes.map(CharSequence::toString) == contextInt }
    if (checks.isEmpty() || ensures.isEmpty()) {
        throw PatchException("Play services checks not found (${checks.size} checks, ${ensures.size} ensures)")
    }
    val apiChecks = ensures.flatMap { (_, m) ->
        m.implementation!!.instructions.mapNotNull { it.methodRef() }
            .filter { it.returnType == "I" && it.parameterTypes.map(CharSequence::toString) == contextInt }
            .mapNotNull { ref -> resolveMethod(ref.definingClass, ref.name, contextInt, "I") }
    }
    val returnSuccess = (checks + apiChecks).distinctBy { (c, m) -> c.type + m.name }
    returnSuccess.forEach { (c, m) -> mutable(c, m).addInstructions(0, "const/4 v0, 0x0\nreturn v0") }
    ensures.forEach { (c, m) -> mutable(c, m).addInstruction(0, "return-void") }
    return returnSuccess.size + ensures.size
}

/** [name]([parameters])[returnType] in [type] or the nearest app class above it that declares it. */
private fun resolveMethod(type: String, name: String, parameters: List<String>, returnType: String) =
    generateSequence(classDefByOrNull(type)) { c -> c.superclass?.takeIf(::isAppCode)?.let { classDefByOrNull(it) } }
        .firstNotNullOfOrNull { c ->
            c.methods.firstOrNull {
                it.name == name && it.returnType == returnType && it.implementation != null &&
                    it.parameterTypes.map(CharSequence::toString) == parameters
            }?.let { c to it }
        }

// ---- MicroG-RE check ----

private fun hookMicroGCheck() {
    val type = "L" + SIGN_IN_ACTIVITY.replace('.', '/') + ";"
    val (classDef, onCreate) = resolveMethod(type, "onCreate", listOf("Landroid/os/Bundle;"), "V")
        ?: throw PatchException("onCreate of $SIGN_IN_ACTIVITY not found")
    mutable(classDef, onCreate)
        .addInstruction(0, "invoke-static {p0}, $YTM_CAR_SUPPORT->checkMicroG(Landroid/app/Activity;)V")
}
