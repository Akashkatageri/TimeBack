package com.example.timeback.domain

/**
 * Pure Kotlin matcher for Chrome Social Guard (Option A).
 * Evaluates in-memory Chrome address-bar text strictly against restricted social hosts and
 * YouTube Shorts, leaving all normal Chrome browsing untouched and storing zero URLs.
 */
object ChromeSocialGuardMatcher {

    data class MatchResult(
        val virtualPackageKey: String,
        val displayName: String,
    )

    private val SOCIAL_HOST_RULES: List<Pair<List<String>, MatchResult>> = listOf(
        listOf("instagram.com", "instagr.am") to MatchResult("chrome.social.instagram", "Instagram (Chrome)"),
        listOf("facebook.com", "fb.com") to MatchResult("chrome.social.facebook", "Facebook (Chrome)"),
        listOf("reddit.com", "redd.it") to MatchResult("chrome.social.reddit", "Reddit (Chrome)"),
        listOf("x.com", "twitter.com") to MatchResult("chrome.social.x", "X (Chrome)"),
    )

    /**
     * Inspects transient address-bar text (e.g. "m.youtube.com/shorts/abc", "https://www.instagram.com/reels/").
     * Returns null for normal Chrome browsing, search queries, new-tab placeholders, and non-Shorts YouTube URLs.
     */
    fun matchRestrictedUrl(rawBarText: String?): MatchResult? {
        val candidate = rawBarText?.trim()?.lowercase() ?: return null
        if (candidate.isEmpty() || candidate.contains(' ')) return null

        val withoutScheme = candidate
            .removePrefix("https://")
            .removePrefix("http://")

        val hostAndPath = withoutScheme.substringBefore('?').substringBefore('#')
        val host = hostAndPath.substringBefore('/').substringBefore(':').trim('.')
        val path = "/" + hostAndPath.substringAfter('/', missingDelimiterValue = "")

        if (host.isEmpty() || !host.contains('.')) return null

        for ((domains, result) in SOCIAL_HOST_RULES) {
            if (domains.any { domain -> host == domain || host.endsWith(".$domain") }) {
                return result
            }
        }

        val isYouTubeHost = host == "youtube.com" ||
            host.endsWith(".youtube.com") ||
            host == "youtu.be"
        if (isYouTubeHost && (path == "/shorts" || path.startsWith("/shorts/"))) {
            return MatchResult("chrome.social.youtube_shorts", "YouTube Shorts (Chrome)")
        }

        return null
    }
}
