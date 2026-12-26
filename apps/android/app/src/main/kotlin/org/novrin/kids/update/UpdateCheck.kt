package org.novrin.kids.update

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Pure decision logic for the self-update (docs/ANDROID_PROVISIONING.md, "Automatic updates"). No Android types,
 * so all of it runs in JVM unit tests.
 */

/** MAJOR.MINOR.PATCH, compared numerically. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version): Int = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)

    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val NAME = Regex("""^(\d{1,9})\.(\d{1,9})\.(\d{1,9})$""")

        // A release tag: v, MAJOR.MINOR.PATCH, then an optional -suffix that does not change the number
        // (the release workflow derives versionName/versionCode the same way: scripts/android-version.sh).
        private val TAG = Regex("""^v(\d{1,9})\.(\d{1,9})\.(\d{1,9})(-[0-9A-Za-z._+-]+)?$""")

        /** BuildConfig.VERSION_NAME, e.g. "0.1.1". Null when it is not MAJOR.MINOR.PATCH. */
        fun parseName(name: String): Version? = NAME.matchEntire(name)?.let(::of)

        /** A release tag, e.g. "v0.1.2" or "v0.1.2-rc1". Null when malformed. */
        fun parseTag(tag: String): Version? = TAG.matchEntire(tag)?.let(::of)

        private fun of(m: MatchResult) = Version(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt())
    }
}

/** The fields of GitHub's "latest release" response that the updater uses: asset name to download URL. */
data class Release(val tag: String, val assets: Map<String, String>)

const val SUMS_ASSET = "SHA256SUMS-android.txt"

fun apkAssetName(tag: String) = "NovrinKids-Android-$tag.apk"

/** Novrin Study's APK in the same release (docs/ADR/0001-novrin-study-separate-app.md, decision 2). */
fun studyApkAssetName(tag: String) = "NovrinStudy-Android-$tag.apk"

/** Parses GET /repos/{owner}/{repo}/releases/latest. Null when the body is not a release. */
fun parseRelease(json: String): Release? {
    val o = try {
        Json.parseToJsonElement(json) as? JsonObject
    } catch (e: SerializationException) {
        null
    } ?: return null
    val tag = (o["tag_name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
    val assets = (o["assets"] as? JsonArray).orEmpty().mapNotNull { a ->
        val asset = a as? JsonObject ?: return@mapNotNull null
        val name = (asset["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        val url = (asset["browser_download_url"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapNotNull null
        name to url
    }.toMap()
    return Release(tag, assets)
}

/**
 * The SHA-256 (lowercase hex) that a `sha256sum` output lists for [fileName], or null when it is missing, malformed
 * or listed twice with different values. Accepts text ("hash  name") and binary ("hash *name") lines.
 */
fun sha256For(sums: String, fileName: String): String? {
    val line = Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""")
    val found = sums.lineSequence()
        .mapNotNull { line.matchEntire(it.trimEnd('\r')) }
        .filter { it.groupValues[2] == fileName }
        .map { it.groupValues[1].lowercase() }
        .toSet()
    return found.singleOrNull()
}

sealed interface Decision {
    /** The release is not newer than the installed version. */
    data object UpToDate : Decision

    /** Nothing to do, with the reason for the log: bad tag, bad installed version, missing asset. */
    data class Skip(val reason: String) : Decision

    data class Update(val tag: String, val apkName: String, val apkUrl: String, val sumsUrl: String) : Decision
}

/** Whether to install [release] over the installed [installedVersionName]. Only plain vMAJOR.MINOR.PATCH tags are targets. */
fun decide(installedVersionName: String, release: Release): Decision {
    val installed = Version.parseName(installedVersionName) ?: return Decision.Skip("installed version '$installedVersionName' is not MAJOR.MINOR.PATCH")
    val offered = Version.parseTag(release.tag) ?: return Decision.Skip("release tag '${release.tag}' is not vMAJOR.MINOR.PATCH")
    // v0.2.0-rc1 builds as versionName 0.2.0, so a phone that installed it would never take the final v0.2.0.
    // The release workflow marks such tags as prereleases; this holds if one is published as the latest anyway.
    if ('-' in release.tag) return Decision.Skip("release tag '${release.tag}' is a prerelease")
    if (offered <= installed) return Decision.UpToDate
    val apkName = apkAssetName(release.tag)
    val apkUrl = release.assets[apkName] ?: return Decision.Skip("release ${release.tag} has no $apkName")
    val sumsUrl = release.assets[SUMS_ASSET] ?: return Decision.Skip("release ${release.tag} has no $SUMS_ASSET")
    return Decision.Update(release.tag, apkName, apkUrl, sumsUrl)
}

sealed interface StudyDecision {
    /** Novrin Study is installed at the release's versionCode or later. */
    data object UpToDate : StudyDecision

    /** Nothing to do, with the reason for the log: no Study APK in the release (older releases), bad tag. */
    data class Skip(val reason: String) : StudyDecision

    data class Install(val versionCode: Long, val apkName: String, val apkUrl: String, val sumsUrl: String) : StudyDecision

    /**
     * The installed Novrin Study is not signed by Novrin (policy.NovrinStudyTrust): Android would refuse to replace it,
     * so it is never downloaded nor the install restriction lifted for it. [versionCode]: the release's.
     */
    data class NotNovrin(val versionCode: Long) : StudyDecision
}

/** The Novrin Study [versionCode] whose install was tried [count] times without it being installed since. */
data class StudyInstallFailures(val versionCode: Long, val count: Int) {
    companion object {
        /** Installs of one versionCode tried before it is skipped until the release's versionCode changes. */
        const val MAX = 2

        /** The record after one more install of [versionCode] was tried (the restriction lifted) on top of [previous]. */
        fun next(previous: StudyInstallFailures?, versionCode: Long): StudyInstallFailures =
            if (previous?.versionCode == versionCode) previous.copy(count = previous.count + 1) else StudyInstallFailures(versionCode, 1)
    }
}

/**
 * versionCode MAJOR*10000 + MINOR*100 + PATCH, as the release workflow builds it (scripts/android-version.sh). Null
 * when the script would refuse the version (MINOR or PATCH of 100 or more, MAJOR over 5 digits, 0.0.0).
 */
fun versionCode(v: Version): Long? {
    if (v.minor >= 100 || v.patch >= 100 || v.major > 99_999) return null
    val code = v.major * 10_000L + v.minor * 100L + v.patch
    return code.takeIf { it in 1..2_100_000_000L }
}

/**
 * Whether to install Novrin Study from [release], with [installedVersionCode] null when it is not installed. Called only
 * once Novrin Kids itself needs no update from [release] ([decide] gave [Decision.UpToDate]), so Kids goes first.
 * [signedByNovrin]: the installed Study's signers are Novrin Kids' own (ignored when it is not installed). [failures]:
 * the install tried and not yet seen installed; after [StudyInstallFailures.MAX] of the release's versionCode it is
 * skipped until the release's versionCode changes.
 */
fun decideStudy(
    installedVersionCode: Long?,
    release: Release,
    signedByNovrin: Boolean = true,
    failures: StudyInstallFailures? = null,
): StudyDecision {
    val apkName = studyApkAssetName(release.tag)
    val apkUrl = release.assets[apkName] ?: return StudyDecision.Skip("release ${release.tag} has no $apkName")
    val sumsUrl = release.assets[SUMS_ASSET] ?: return StudyDecision.Skip("release ${release.tag} has no $SUMS_ASSET")
    if ('-' in release.tag) return StudyDecision.Skip("release tag '${release.tag}' is a prerelease")
    val offered = Version.parseTag(release.tag)?.let(::versionCode)
        ?: return StudyDecision.Skip("release tag '${release.tag}' has no versionCode")
    if (installedVersionCode != null && !signedByNovrin) return StudyDecision.NotNovrin(offered)
    if (installedVersionCode != null && installedVersionCode >= offered) return StudyDecision.UpToDate
    if (failures != null && failures.versionCode == offered && failures.count >= StudyInstallFailures.MAX) {
        return StudyDecision.Skip("versionCode $offered failed to install ${failures.count} times; waiting for a new release")
    }
    return StudyDecision.Install(offered, apkName, apkUrl, sumsUrl)
}

/**
 * Whether an update may download over a network with these capabilities. Automatic checks: unmetered only (a Wi-Fi
 * router flagged metered waits). A manual check ("Check for updates" on the status screen): any Wi-Fi, metered or
 * not, or another unmetered network. Never on mobile data, even unmetered.
 */
fun networkAllowed(manual: Boolean, wifi: Boolean, cellular: Boolean, unmetered: Boolean): Boolean =
    if (manual) !cellular && (wifi || unmetered) else unmetered
