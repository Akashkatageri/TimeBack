package com.example.timeback.domain

/**
 * Tracks all currently visible or Picture-in-Picture / floating application packages from raw
 * Android UsageEvents transitions rather than collapsing visibility to a single newest activity.
 */
class ForegroundWindowTracker(
    private val pipGraceMs: Long = DEFAULT_PIP_GRACE_MS,
) {
    private data class ComponentKey(
        val packageName: String,
        val className: String,
    )

    private val resumedComponents = linkedMapOf<ComponentKey, Long>()
    private val pausedComponents = linkedMapOf<ComponentKey, Long>()
    var isInteractive: Boolean = true
        private set

    fun processEvents(events: List<RawUsageEvent>) {
        if (events.isEmpty()) return
        val ordered = events.sortedBy { it.timestampMs }
        for (event in ordered) {
            processEvent(event)
        }
    }

    fun processEvent(event: RawUsageEvent) {
        val pkg = event.packageName
        when (event.type) {
            RawEventType.ACTIVITY_RESUMED -> {
                if (pkg.isBlank()) return
                val key = ComponentKey(pkg, event.className)
                pausedComponents.remove(key)
                pausedComponents.remove(ComponentKey(pkg, "*"))
                resumedComponents[key] = event.timestampMs
            }

            RawEventType.ACTIVITY_PAUSED -> {
                if (pkg.isBlank()) return
                removeMatchingKeys(resumedComponents, pkg, event.className)
                val safeClass = event.className.ifBlank { "*" }
                pausedComponents.putIfAbsent(ComponentKey(pkg, safeClass), event.timestampMs)
            }

            RawEventType.ACTIVITY_STOPPED,
            RawEventType.ACTIVITY_DESTROYED -> {
                if (pkg.isBlank()) return
                removeMatchingKeys(resumedComponents, pkg, event.className)
                removeMatchingKeys(pausedComponents, pkg, event.className)
            }

            RawEventType.SCREEN_INTERACTIVE,
            RawEventType.KEYGUARD_HIDDEN -> {
                isInteractive = true
            }

            RawEventType.SCREEN_NON_INTERACTIVE -> {
                isInteractive = false
            }

            RawEventType.KEYGUARD_SHOWN -> Unit

            RawEventType.DEVICE_SHUTDOWN,
            RawEventType.DEVICE_STARTUP -> {
                resumedComponents.clear()
                pausedComponents.clear()
                if (event.type == RawEventType.DEVICE_SHUTDOWN) {
                    isInteractive = false
                }
            }
        }
    }

    fun onScreenInteractive() {
        isInteractive = true
    }

    fun onScreenNonInteractive() {
        isInteractive = false
    }

    /**
     * Returns visible packages at [nowMs] sorted most-recently-resumed first, including:
     * - Any package with a resumed component (fullscreen, split-screen, multi-resume floating windows).
     * - Any package left PAUSED without STOPPED/DESTROYED for at least [pipGraceMs] (PiP windows).
     */
    fun visiblePackages(nowMs: Long): List<String> {
        if (!isInteractive) return emptyList()

        val seen = linkedSetOf<String>()
        resumedComponents.entries
            .sortedByDescending { it.value }
            .forEach { (key, _) -> seen.add(key.packageName) }

        pausedComponents.entries
            .filter { (_, pausedAtMs) -> nowMs - pausedAtMs >= pipGraceMs }
            .sortedByDescending { it.value }
            .forEach { (key, _) -> seen.add(key.packageName) }

        return seen.toList()
    }

    /**
     * Returns the latest ACTIVITY_RESUMED timestamp recorded for each currently resumed package.
     */
    fun latestResumedByPackage(): Map<String, Long> {
        if (resumedComponents.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Long>()
        for ((key, ts) in resumedComponents) {
            val prev = result[key.packageName]
            if (prev == null || ts > prev) {
                result[key.packageName] = ts
            }
        }
        return result
    }

    private fun removeMatchingKeys(
        map: MutableMap<ComponentKey, Long>,
        packageName: String,
        className: String,
    ) {
        if (className.isBlank()) {
            val iter = map.keys.iterator()
            while (iter.hasNext()) {
                if (iter.next().packageName == packageName) iter.remove()
            }
        } else {
            map.remove(ComponentKey(packageName, className))
        }
    }

    companion object {
        const val DEFAULT_PIP_GRACE_MS = 1_500L
    }
}
