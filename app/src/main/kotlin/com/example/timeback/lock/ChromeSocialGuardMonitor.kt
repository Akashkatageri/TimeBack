package com.example.timeback.lock

import android.view.accessibility.AccessibilityNodeInfo
import com.example.timeback.domain.ChromeSocialGuardMatcher

/**
 * Isolated Experimental Module (Option A):
 * Reads Chrome's address-bar node strictly in-memory when unfocused to detect restricted social
 * sites (Instagram, Facebook, Reddit, X, YouTube Shorts) without storing or logging any URLs.
 */
object ChromeSocialGuardMonitor {

    private val ADDRESS_BAR_VIEW_IDS = listOf(
        "com.android.chrome:id/url_bar",
        "com.chrome.beta:id/url_bar",
        "com.chrome.dev:id/url_bar",
        "com.chrome.canary:id/url_bar",
    )

    fun detectRestrictedChromeTarget(
        rootNode: AccessibilityNodeInfo?,
        chromePackageName: String,
    ): ChromeSocialGuardMatcher.MatchResult? {
        if (rootNode == null) return null

        val specificId = "$chromePackageName:id/url_bar"
        val candidateIds = listOf(specificId) + ADDRESS_BAR_VIEW_IDS.filter { it != specificId }

        for (viewId in candidateIds) {
            val found = runCatching { rootNode.findAccessibilityNodeInfosByViewId(viewId) }.getOrNull()
                ?: continue
            for (node in found) {
                val isEditing = node.isFocused
                val rawUrl = node.text?.toString()
                if (!isEditing && !rawUrl.isNullOrBlank()) {
                    val matched = ChromeSocialGuardMatcher.matchRestrictedUrl(rawUrl)
                    if (matched != null) return matched
                }
            }
            if (found.isNotEmpty()) {
                return null
            }
        }
        return null
    }
}
