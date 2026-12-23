package com.example.timeback.domain

data class SocialAppPreset(
    val id: String,
    val displayName: String,
    val packageNames: Set<String>,
    val chromeUrl: String,
)

/**
 * Policy constants and validation helpers for Timeback's Social Media App Lock.
 * WhatsApp packages are permanently excluded so personal messaging is never interrupted.
 */
object SocialLockPolicy {

    const val MIN_PASSWORD_LENGTH = 20
    const val MINDFUL_WAIT_SECONDS = 10
    const val RESET_COOLDOWN_MS = 24L * TimeFormatting.MILLIS_PER_HOUR
    const val SELF_PACKAGE_NAME = "com.example.timeback"

    val EXCLUDED_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
    )

    val YOUTUBE_PACKAGES: Set<String> = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube",
    )

    val CHROME_PACKAGES: Set<String> = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
    )

    val DEFAULT_PRESETS: List<SocialAppPreset> = listOf(
        SocialAppPreset(
            id = "instagram",
            displayName = "Instagram",
            packageNames = setOf("com.instagram.android", "com.instagram.lite"),
            chromeUrl = "https://www.instagram.com/",
        ),
        SocialAppPreset(
            id = "facebook",
            displayName = "Facebook",
            packageNames = setOf("com.facebook.katana", "com.facebook.lite"),
            chromeUrl = "https://www.facebook.com/",
        ),
        SocialAppPreset(
            id = "reddit",
            displayName = "Reddit",
            packageNames = setOf("com.reddit.frontpage"),
            chromeUrl = "https://www.reddit.com/",
        ),
        SocialAppPreset(
            id = "x",
            displayName = "X (Twitter)",
            packageNames = setOf("com.twitter.android", "com.twitter.android.lite"),
            chromeUrl = "https://x.com/",
        ),
    )

    val DEFAULT_LOCKED_PACKAGES: Set<String> = DEFAULT_PRESETS
        .flatMap { it.packageNames }
        .toSet()

    fun isPermanentlyExcluded(packageName: String): Boolean {
        return packageName in EXCLUDED_PACKAGES || packageName == SELF_PACKAGE_NAME
    }

    fun isYouTubePackage(packageName: String): Boolean = packageName in YOUTUBE_PACKAGES

    fun isChromePackage(packageName: String): Boolean = packageName in CHROME_PACKAGES

    /**
     * Filters out permanently excluded packages (WhatsApp, WhatsApp Business, and Timeback itself)
     * as well as YouTube/Chrome packages that have dedicated controls.
     */
    fun filterAllowedCustomPackages(packages: Set<String>): Set<String> {
        return packages.filterNotTo(mutableSetOf()) { pkg ->
            pkg.isBlank() ||
                isPermanentlyExcluded(pkg) ||
                isYouTubePackage(pkg) ||
                isChromePackage(pkg)
        }
    }

    fun chromeFallbackUrlFor(packageName: String): String? {
        if (isYouTubePackage(packageName)) return "https://www.youtube.com/"
        return DEFAULT_PRESETS.firstOrNull { packageName in it.packageNames }?.chromeUrl
    }

    fun friendlyNameFor(packageName: String, resolvedAppName: String? = null): String {
        if (isYouTubePackage(packageName)) return "YouTube"
        DEFAULT_PRESETS.firstOrNull { packageName in it.packageNames }?.let { return it.displayName }
        return resolvedAppName?.takeIf { it.isNotBlank() }
            ?: packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
    }

    /**
     * Validates a newly chosen or updated app-lock password.
     * Biometrics are never permitted; password must be at least 20 characters long.
     */
    fun validateNewPassword(password: String, confirmation: String): String? {
        if (password.length < MIN_PASSWORD_LENGTH) {
            return "Password must be at least $MIN_PASSWORD_LENGTH characters (${password.length}/$MIN_PASSWORD_LENGTH)."
        }
        if (password.isBlank()) {
            return "Password cannot be blank whitespace."
        }
        val nonWhitespaceCount = password.count { !it.isWhitespace() }
        if (nonWhitespaceCount < MIN_PASSWORD_LENGTH / 2) {
            return "Include at least ${MIN_PASSWORD_LENGTH / 2} non-space characters."
        }
        if (password != confirmation) {
            return "Passwords do not match."
        }
        return null
    }
}
