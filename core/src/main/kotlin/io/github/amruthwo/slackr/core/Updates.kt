// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.core

import kotlinx.serialization.Serializable

object Versions {
    /** Parses "v1.2.3", "1.2.3-debug" etc. into comparable parts. Non-numeric parts count as 0. */
    fun parse(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.toIntOrNull() ?: 0 }

    /** True if [candidate] is a strictly newer version than [current]. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parse(candidate)
        val b = parse(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}

/**
 * What a peer serves at `/version`, so nearby phones can update from it with no internet. A peer serves
 * its own installed APK at `/apk`; that only installs over a build with the same application id, and a
 * per-CPU `full` APK only on a phone that runs that CPU type.
 */
@Serializable
data class PeerBuild(
    val applicationId: String,
    val versionName: String,
    val versionCode: Int,
    val flavor: String,
    /** The CPU types the served APK has native code for; empty = runs anywhere. */
    val abis: List<String> = emptyList(),
) {
    fun canUpdate(myApplicationId: String, myVersionName: String, mySupportedAbis: List<String>): Boolean =
        applicationId == myApplicationId &&
            Versions.isNewer(versionName, myVersionName) &&
            (abis.isEmpty() || abis.any { it in mySupportedAbis })
}

/** Release asset names, as the release workflow writes them: `Slackr-0.2.0-arm64.apk`, `Slackr-0.2.0-lite.apk`. */
object ReleaseAssets {
    private val abiTags = linkedMapOf("arm64-v8a" to "arm64", "armeabi-v7a" to "armv7", "x86_64" to "x86_64")

    /** Picks the APK for this build, or null if the release has none for it. */
    fun pick(assetNames: List<String>, flavor: String, supportedAbis: List<String>): String? {
        val apks = assetNames.filter { it.endsWith(".apk") && !it.contains("debug") }
        if (flavor == "lite") return apks.firstOrNull { it.endsWith("-lite.apk") }
        for (abi in supportedAbis) {
            val tag = abiTags[abi] ?: continue
            apks.firstOrNull { it.endsWith("-$tag.apk") }?.let { return it }
        }
        return null
    }
}
