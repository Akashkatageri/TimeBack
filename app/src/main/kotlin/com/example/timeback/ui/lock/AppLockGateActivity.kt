package com.example.timeback.ui.lock

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.timeback.data.AppPreferences
import com.example.timeback.domain.RollingQuotaResult
import com.example.timeback.lock.SocialLockController
import com.example.timeback.ui.theme.TimebackTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen intervention, password challenge, and mandatory session duration picker
 * shown whenever a locked social app or restricted Chrome social URL is intercepted.
 */
class AppLockGateActivity : ComponentActivity() {

    private var launchArgs by mutableStateOf<GateArgs?>(null)
    private var fullScreenRequiredLock by mutableStateOf(false)
    private var layoutGuardListener: View.OnLayoutChangeListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        launchArgs = parseArgs(intent)

        val controller = SocialLockController.getInstance(applicationContext)
        val guardListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            evaluateWindowSecurityState(controller)
        }
        layoutGuardListener = guardListener
        window.decorView.addOnLayoutChangeListener(guardListener)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val key = launchArgs?.targetKey.orEmpty()
                    controller.recordLeaveToHome(key)
                    finish()
                }
            },
        )

        setContent {
            val args = launchArgs ?: GateArgs(
                targetKey = "",
                displayName = "Social App",
                isYouTubeShortsOnly = false,
                isFromChrome = false,
                mode = GateLaunchMode.PROMPT,
                launchNonce = 0L,
            )
            val prefs = remember { AppPreferences.getInstance(applicationContext) }
            val scope = rememberCoroutineScope()
            var quota by remember(args) { mutableStateOf<RollingQuotaResult?>(null) }

            LaunchedEffect(args) {
                quota = withContext(Dispatchers.IO) {
                    controller.getRollingQuota()
                }
            }

            TimebackTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    val currentQuota = quota
                    if (currentQuota == null) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    } else {
                        androidx.compose.runtime.key(args) {
                            val chromeGuard = prefs.current().chromeSocialGuardEnabled
                            AppLockGateScreen(
                                displayName = args.displayName,
                                targetKey = args.targetKey,
                                isFromChrome = args.isFromChrome,
                                chromeGuardEnabled = chromeGuard,
                                launchMode = args.mode,
                                quota = currentQuota,
                                fullScreenRequired = fullScreenRequiredLock,
                                onOpenInChrome = {
                                    controller.openTargetInChrome(args.targetKey)
                                    finishAndRemoveTask()
                                },
                                onLeaveToHome = {
                                    controller.recordLeaveToHome(args.targetKey)
                                    finishAndRemoveTask()
                                },
                                onConfirmUnlock = { requestedMinutes ->
                                    scope.launch(Dispatchers.IO) {
                                        val (granted, launchIntent) = controller.grantSessionAndBuildLaunchIntent(
                                            targetKey = args.targetKey,
                                            displayName = args.displayName,
                                            requestedMinutes = requestedMinutes,
                                            isYouTubeShortsOnly = args.isYouTubeShortsOnly,
                                            isFromChrome = args.isFromChrome,
                                        )
                                        withContext(Dispatchers.Main) {
                                            if (granted) {
                                                launchIntent?.let { intent ->
                                                    runCatching { startActivity(intent) }
                                                }
                                                finishAndRemoveTask()
                                            } else {
                                                quota = controller.getRollingQuota()
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        evaluateWindowSecurityState(SocialLockController.getInstance(applicationContext))
    }

    override fun onPause() {
        SocialLockController.getInstance(applicationContext).onGateActivityPaused()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        SocialLockController.getInstance(applicationContext).onGateWindowFocusChanged(hasFocus)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        evaluateWindowSecurityState(SocialLockController.getInstance(applicationContext))
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        evaluateWindowSecurityState(SocialLockController.getInstance(applicationContext))
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        evaluateWindowSecurityState(SocialLockController.getInstance(applicationContext))
    }

    override fun onDestroy() {
        layoutGuardListener?.let { listener ->
            runCatching { window.decorView.removeOnLayoutChangeListener(listener) }
        }
        layoutGuardListener = null
        SocialLockController.getInstance(applicationContext).onGateActivityPaused()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchArgs = parseArgs(intent)
        evaluateWindowSecurityState(SocialLockController.getInstance(applicationContext))
    }

    private fun evaluateWindowSecurityState(controller: SocialLockController) {
        if (isFullScreenWindow()) {
            fullScreenRequiredLock = false
            controller.onGateActivityShown(isFullScreen = true)
        } else {
            fullScreenRequiredLock = true
            val args = launchArgs
            controller.onGateWindowCompromised(
                targetKey = args?.targetKey.orEmpty(),
                displayName = args?.displayName ?: "Social App",
            )
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    finishAndRemoveTask()
                }
            }
        }
    }

    private fun isFullScreenWindow(): Boolean {
        if (isInMultiWindowMode || isInPictureInPictureMode) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val current = windowManager.currentWindowMetrics.bounds
            val max = windowManager.maximumWindowMetrics.bounds
            val maxArea = max.width().toLong() * max.height().toLong()
            val currentArea = current.width().toLong() * current.height().toLong()
            if (maxArea > 0L && currentArea * 100L < maxArea * 85L) {
                return false
            }
            if (max.width() > 0 && current.width().toLong() * 100L < max.width().toLong() * 85L) {
                return false
            }
        }

        val decor = window?.decorView ?: return true
        if (decor.width <= 0 || decor.height <= 0) return true
        val dm = resources.displayMetrics
        val maxWidth = dm.widthPixels.toLong()
        val maxHeight = dm.heightPixels.toLong()
        if (maxWidth > 0L && decor.width.toLong() * 100L < maxWidth * 85L) {
            return false
        }
        val imeVisible = ViewCompat.getRootWindowInsets(decor)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (!imeVisible && maxHeight > 0L) {
            val currentArea = decor.width.toLong() * decor.height.toLong()
            val maxArea = maxWidth * maxHeight
            if (currentArea * 100L < maxArea * 85L) {
                return false
            }
        }
        return true
    }

    private data class GateArgs(
        val targetKey: String,
        val displayName: String,
        val isYouTubeShortsOnly: Boolean,
        val isFromChrome: Boolean,
        val mode: GateLaunchMode,
        val launchNonce: Long,
    )

    private fun parseArgs(intent: Intent): GateArgs {
        val modeRaw = intent.getStringExtra(EXTRA_MODE) ?: GateLaunchMode.PROMPT.name
        val mode = runCatching { GateLaunchMode.valueOf(modeRaw) }.getOrDefault(GateLaunchMode.PROMPT)
        return GateArgs(
            targetKey = intent.getStringExtra(EXTRA_TARGET_KEY).orEmpty(),
            displayName = intent.getStringExtra(EXTRA_DISPLAY_NAME).orEmpty().ifBlank { "Social App" },
            isYouTubeShortsOnly = intent.getBooleanExtra(EXTRA_YT_SHORTS, false),
            isFromChrome = intent.getBooleanExtra(EXTRA_FROM_CHROME, false),
            mode = mode,
            launchNonce = System.nanoTime(),
        )
    }

    companion object {
        private const val EXTRA_TARGET_KEY = "extra_target_key"
        private const val EXTRA_DISPLAY_NAME = "extra_display_name"
        private const val EXTRA_YT_SHORTS = "extra_yt_shorts"
        private const val EXTRA_FROM_CHROME = "extra_from_chrome"
        private const val EXTRA_MODE = "extra_mode"

        fun createIntent(
            context: Context,
            targetKey: String,
            displayName: String,
            isYouTubeShortsOnly: Boolean,
            isFromChrome: Boolean,
            mode: GateLaunchMode,
        ): Intent {
            return Intent(context, AppLockGateActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK
                putExtra(EXTRA_TARGET_KEY, targetKey)
                putExtra(EXTRA_DISPLAY_NAME, displayName)
                putExtra(EXTRA_YT_SHORTS, isYouTubeShortsOnly)
                putExtra(EXTRA_FROM_CHROME, isFromChrome)
                putExtra(EXTRA_MODE, mode.name)
            }
        }
    }
}
