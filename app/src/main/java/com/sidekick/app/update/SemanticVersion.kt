package com.sidekick.app.update

/**
 * Semantic version comparator supporting tags like "v1.10.0", "1.9.0", "2.0", or "1.2.3-beta".
 * Ensures numeric comparison (e.g., 1.10.0 > 1.9.0).
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"

    companion object {
        fun parse(raw: String): SemanticVersion? {
            val cleaned = raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .substringBefore('+')
                .trim()
            if (cleaned.isEmpty()) return null

            val parts = cleaned.split('.')
            if (parts.isEmpty() || parts.size > 4) return null

            val nums = parts.map { it.toIntOrNull() ?: return null }
            val major = nums.getOrElse(0) { return null }
            val minor = nums.getOrElse(1) { 0 }
            val patch = nums.getOrElse(2) { 0 }
            if (major < 0 || minor < 0 || patch < 0) return null

            return SemanticVersion(major, minor, patch)
        }

        fun isNewer(remoteTag: String, installedVersion: String): Boolean {
            val remote = parse(remoteTag) ?: return false
            val installed = parse(installedVersion) ?: return false
            return remote > installed
        }
    }
}
