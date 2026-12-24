package com.example.timeback.ui.lock

import android.content.Context
import android.content.Intent
import android.os.Bundle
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        launchArgs = parseArgs(intent)

        val controller = SocialLockController.getInstance(applicationContext)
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
        SocialLockController.getInstance(applicationContext).onGateActivityShown()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        launchArgs = parseArgs(intent)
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
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_TARGET_KEY, targetKey)
                putExtra(EXTRA_DISPLAY_NAME, displayName)
                putExtra(EXTRA_YT_SHORTS, isYouTubeShortsOnly)
                putExtra(EXTRA_FROM_CHROME, isFromChrome)
                putExtra(EXTRA_MODE, mode.name)
            }
        }
    }
}
