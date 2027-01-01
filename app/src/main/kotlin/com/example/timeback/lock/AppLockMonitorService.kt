package com.example.timeback.lock

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.domain.ForegroundWindowTracker
import com.example.timeback.domain.SocialLockPolicy
import com.example.timeback.notifications.TimebackNotifications
import com.example.timeback.ui.lock.GateLaunchMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight foreground monitor using UsageStatsManager + Display over other apps
 * (without AccessibilityService) so Timeback enforces social limits while staying
 * compatible with Google Play Protect Enhanced Fraud Protection.
 */
class AppLockMonitorService : Service() {

    private lateinit var controller: SocialLockController
    private lateinit var usageSource: AndroidUsageSource
    private var windowManager: WindowManager? = null
    private var shieldView: LinearLayout? = null
    private var shieldSubtitleView: TextView? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollJob: Job? = null

    @Volatile
    private var lastEventQueryMs: Long = 0L

    private val windowTracker = ForegroundWindowTracker()

    @Volatile
    private var activeShieldTargetKey: String? = null

    @Volatile
    private var activeShieldMessage: String? = null

    @Volatile
    private var activeShieldIsFloating: Boolean = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    mainHandler.post { hideShieldOnMainThread() }
                    windowTracker.onScreenNonInteractive()
                    controller.onScreenTurnedOff()
                }
                Intent.ACTION_SCREEN_ON -> {
                    windowTracker.onScreenInteractive()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        controller = SocialLockController.getInstance(applicationContext)
        usageSource = AndroidUsageSource(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        controller.onShowOverlayShield = { appName, message, targetKey, isFloatingOrPip ->
            mainHandler.post { showShieldOnMainThread(appName, message, targetKey, isFloatingOrPip) }
        }
        controller.onHideOverlayShield = {
            mainHandler.post { hideShieldOnMainThread() }
        }
        controller.onEjectForeground = {
            mainHandler.post {
                val home = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                applicationContext.startActivity(home)
            }
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!SocialLockPermissionMonitor.checkStatus(this).allRequiredGranted) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForegroundSafely()
        controller.reconcileOnStartupOrResume()
        ensurePollingStarted()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        pollJob?.cancel()
        serviceScope.cancel()
        runCatching { unregisterReceiver(screenReceiver) }
        hideShieldOnMainThread()
        controller.onShowOverlayShield = null
        controller.onHideOverlayShield = null
        controller.onEjectForeground = null
        super.onDestroy()
    }

    private fun startForegroundSafely() {
        val notification = TimebackNotifications.buildAppLockMonitorNotification(applicationContext)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    TimebackNotifications.LOCK_MONITOR_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(TimebackNotifications.LOCK_MONITOR_NOTIFICATION_ID, notification)
            }
        }.onFailure {
            stopSelf()
        }
    }

    private fun ensurePollingStarted() {
        if (pollJob?.isActive == true) return
        lastEventQueryMs = (System.currentTimeMillis() - COLD_BOOTSTRAP_LOOKBACK_MS).coerceAtLeast(0L)
        pollJob = serviceScope.launch {
            while (isActive) {
                val perms = SocialLockPermissionMonitor.checkStatus(applicationContext)
                if (!perms.allRequiredGranted) {
                    stopSelf()
                    break
                }

                if (usageSource.isDeviceInteractive() && !usageSource.isDeviceLocked()) {
                    pollForegroundPackage()
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun pollForegroundPackage() {
        val nowMs = System.currentTimeMillis()
        val windowStart = if (lastEventQueryMs > 0L) {
            lastEventQueryMs
        } else {
            (nowMs - COLD_BOOTSTRAP_LOOKBACK_MS).coerceAtLeast(0L)
        }
        if (nowMs <= windowStart) return

        val rawEvents = runCatching {
            usageSource.queryRawEvents(windowStart, nowMs)
        }.getOrDefault(emptyList())

        val freshEvents = rawEvents.filter { it.timestampMs > lastEventQueryMs }
        if (freshEvents.isNotEmpty()) {
            windowTracker.processEvents(freshEvents)
            lastEventQueryMs = freshEvents.maxOf { it.timestampMs }
        }

        val visiblePackages = windowTracker.visiblePackages(nowMs)
        val latestResumed = windowTracker.latestResumedByPackage()
        controller.evaluateVisiblePackages(visiblePackages, nowMs, latestResumed)
    }

    private fun showShieldOnMainThread(
        appName: String,
        message: String,
        targetKey: String,
        isFloatingOrPip: Boolean,
    ) {
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return
        if (shieldView != null && activeShieldTargetKey == targetKey && activeShieldIsFloating == isFloatingOrPip) {
            if (activeShieldMessage != message) {
                shieldSubtitleView?.text = message
                activeShieldMessage = message
            }
            return
        }
        hideShieldOnMainThread()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#EFF4F2"))
            val pad = (32 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }

        val titleView = TextView(this).apply {
            text = "$appName is paused"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111C1A"))
            gravity = Gravity.CENTER
        }
        val subtitleView = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(Color.parseColor("#546460"))
            gravity = Gravity.CENTER
            val topMargin = (12 * resources.displayMetrics.density).toInt()
            setPadding(0, topMargin, 0, topMargin * 2)
        }
        val openChromeButton = if (SocialLockPolicy.chromeFallbackUrlFor(targetKey) != null) {
            Button(this).apply {
                text = "Open in Chrome"
                setOnClickListener {
                    // Keep overlay attached while PendingIntent launches Chrome, then dismiss
                    controller.openTargetInChrome(targetKey)
                }
            }
        } else null
        val openGateButton = Button(this).apply {
            text = "Open Timeback Lock"
            setOnClickListener {
                // Keep overlay attached while launching Gate so Android 15/16 allows the launch;
                // AppLockGateActivity.onResume() hides the shield once rendered.
                controller.launchGateFromOverlay(
                    targetKey = targetKey,
                    displayName = appName,
                    mode = GateLaunchMode.PROMPT,
                )
            }
        }
        val leaveButton = Button(this).apply {
            text = if (isFloatingOrPip) "Go Home (close ✕)" else "Go Home"
            setOnClickListener {
                controller.recordLeaveToHome(targetKey)
            }
        }
        val appInfoButton = if (isFloatingOrPip && targetKey.isNotBlank()) {
            Button(this).apply {
                text = "App Info (Force stop)"
                setOnClickListener {
                    controller.openTargetAppInfo(targetKey)
                }
            }
        } else null

        container.addView(titleView)
        container.addView(subtitleView)
        openChromeButton?.let { container.addView(it) }
        container.addView(openGateButton)
        container.addView(leaveButton)
        appInfoButton?.let { container.addView(it) }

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
            shieldSubtitleView = subtitleView
            activeShieldTargetKey = targetKey
            activeShieldMessage = message
            activeShieldIsFloating = isFloatingOrPip
        }
    }

    private fun hideShieldOnMainThread() {
        val current = shieldView ?: return
        shieldView = null
        shieldSubtitleView = null
        activeShieldTargetKey = null
        activeShieldMessage = null
        activeShieldIsFloating = false
        runCatching {
            windowManager?.removeViewImmediate(current)
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 500L
        private const val COLD_BOOTSTRAP_LOOKBACK_MS = 600_000L

        fun ensureRunningIfPermitted(context: Context) {
            val appContext = context.applicationContext
            if (!SocialLockPermissionMonitor.checkStatus(appContext).allRequiredGranted) return
            val intent = Intent(appContext, AppLockMonitorService::class.java)
            runCatching {
                ContextCompat.startForegroundService(appContext, intent)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, AppLockMonitorService::class.java))
            }
        }
    }
}

class AppLockBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            SocialLockController.getInstance(ctx).reconcileOnStartupOrResume()
            AppLockMonitorService.ensureRunningIfPermitted(ctx)
        }
    }
}
