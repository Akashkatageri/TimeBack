package com.example.timeback.lock

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.ui.lock.AppLockGateActivity
import com.example.timeback.ui.lock.GateLaunchMode

/**
 * Accessibility Service guarding locked social media apps in real time.
 * Uses only transient in-memory package/view inspection (zero logging or text capture).
 */
class TimebackAppLockAccessibilityService : AccessibilityService() {

    private lateinit var controller: SocialLockController
    private var windowManager: WindowManager? = null
    private var shieldView: LinearLayout? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var lastContentCheckMs = 0L

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                hideShieldOnMainThread()
                controller.onScreenTurnedOff()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        controller = SocialLockController.getInstance(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        controller.onShowOverlayShield = { appName, message, targetKey, isShorts ->
            mainHandler.post { showShieldOnMainThread(appName, message, targetKey, isShorts) }
        }
        controller.onHideOverlayShield = {
            mainHandler.post { hideShieldOnMainThread() }
        }
        controller.onEjectForeground = { useBackInsteadOfHome ->
            mainHandler.post {
                val action = if (useBackInsteadOfHome) GLOBAL_ACTION_BACK else GLOBAL_ACTION_HOME
                performGlobalAction(action)
            }
        }

        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        ContextCompat.registerReceiver(this, screenOffReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        controller.reconcileOnStartupOrResume()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val ev = event ?: return
        val pkg = ev.packageName?.toString() ?: return

        if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val isInspectable = SocialLockPolicy.isYouTubePackage(pkg) ||
                SocialLockPolicy.isChromePackage(pkg)
            if (!isInspectable) return
            val now = System.currentTimeMillis()
            if ((now - lastContentCheckMs) < 250L) return
            lastContentCheckMs = now
        }

        val root = runCatching { rootInActiveWindow }.getOrNull()
        controller.onForegroundWindowObserved(pkg, root)
    }

    override fun onInterrupt() {
        mainHandler.post { hideShieldOnMainThread() }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOffReceiver) }
        hideShieldOnMainThread()
        controller.onShowOverlayShield = null
        controller.onHideOverlayShield = null
        controller.onEjectForeground = null
        super.onDestroy()
    }

    private fun showShieldOnMainThread(
        appName: String,
        message: String,
        targetKey: String,
        isShortsOnly: Boolean,
    ) {
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return
        hideShieldOnMainThread()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F5F7FA"))
            val pad = (32 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val titleView = TextView(this).apply {
            text = "$appName is paused"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            gravity = Gravity.CENTER
        }
        val subtitleView = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(Color.parseColor("#475569"))
            gravity = Gravity.CENTER
            val topMargin = (12 * resources.displayMetrics.density).toInt()
            setPadding(0, topMargin, 0, topMargin * 2)
        }
        val openGateButton = Button(this).apply {
            text = "Open Timeback Lock"
            setOnClickListener {
                hideShieldOnMainThread()
                val intent = AppLockGateActivity.createIntent(
                    context = applicationContext,
                    targetKey = targetKey,
                    displayName = appName,
                    isYouTubeShortsOnly = isShortsOnly,
                    isFromChrome = targetKey.startsWith("chrome.social."),
                    mode = GateLaunchMode.PROMPT,
                )
                applicationContext.startActivity(intent)
            }
        }
        val leaveButton = Button(this).apply {
            text = "Go Home"
            setOnClickListener {
                controller.recordLeaveToHome(targetKey)
            }
        }

        container.addView(titleView)
        container.addView(subtitleView)
        container.addView(openGateButton)
        container.addView(leaveButton)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )

        runCatching {
            wm.addView(container, params)
            shieldView = container
        }
    }

    private fun hideShieldOnMainThread() {
        val current = shieldView ?: return
        shieldView = null
        runCatching {
            windowManager?.removeViewImmediate(current)
        }
    }
}
