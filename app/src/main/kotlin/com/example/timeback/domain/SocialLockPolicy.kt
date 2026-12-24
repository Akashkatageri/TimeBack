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

    const val MINDFUL_WAIT_SECONDS = 10
    const val SELF_PACKAGE_NAME = "com.example.timeback"

    val CHALLENGE_SENTENCES: List<String> = listOf(
        "Opening this feed trades deep focus for short scrolling right now",
        "My time matters more than endless feeds so this check stays brief",
        "Taking a quick look now and leaving the moment this timer stops",
        "Choosing real goals over passive scrolling when the clock runs out",
        "Using the web version saves my attention instead of mindless taps",
        "Pause and check whether opening this app helps your day right now",
        "Every minute kept away from feeds goes back to things I truly value",
        "Staying intentional for one short check then getting back to work",
    )

    val TAMPER_CHALLENGE_SENTENCES: List<String> = listOf(
        "I accept that weakening this social guard invites more distraction right now",
        "Turning down my focus limits removes a boundary I set for better habits",
        "I am choosing to loosen my app lock restriction rather than keeping my rule",
    )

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

    fun pickChallengeSentence(seed: Long = System.currentTimeMillis()): String {
        val index = ((seed ushr 4) % CHALLENGE_SENTENCES.size.toLong()).toInt().let {
            if (it < 0) -it else it
        }
        return CHALLENGE_SENTENCES[index]
    }

    fun pickTamperChallengeSentence(seed: Long = System.currentTimeMillis()): String {
        val index = ((seed ushr 4) % TAMPER_CHALLENGE_SENTENCES.size.toLong()).toInt().let {
            if (it < 0) -it else it
        }
        return TAMPER_CHALLENGE_SENTENCES[index]
    }

    fun matchesChallengeSentence(typed: String, target: String): Boolean {
        val normalizedTyped = typed.trim().replace(Regex("\\s+"), " ")
        val normalizedTarget = target.trim().replace(Regex("\\s+"), " ")
        return normalizedTyped.isNotEmpty() &&
            normalizedTyped.equals(normalizedTarget, ignoreCase = true)
    }

    fun matchedPrefixLength(typed: String, target: String): Int {
        val limit = minOf(typed.length, target.length)
        var matched = 0
        while (matched < limit && typed[matched].equals(target[matched], ignoreCase = true)) {
            matched += 1
        }
        return matched
    }
}
