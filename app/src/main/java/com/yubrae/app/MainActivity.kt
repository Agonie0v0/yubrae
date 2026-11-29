package com.yubrae.app

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.yubrae.app.core.contract.IntentConstants
import com.yubrae.app.ui.navigation.KairoAppRoot
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private var launchOpenQuickRecord by mutableStateOf(false)
    private var launchEditTransactionId by mutableStateOf<Long?>(null)
    private var launchInitialTab by mutableStateOf<Int?>(null)
    private var launchOpenSmartInput by mutableStateOf(false)
    private var launchReceiptImagePath by mutableStateOf<String?>(null)
    private var isLeavingAppForRecents by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        parseLaunchIntent(intent)

        val container = (applicationContext as KairoApplication).container
        lifecycleScope.launch {
            container.settingsStore.settingsFlow
                .map { it.preventScreenshotEnabled }
                .distinctUntilChanged()
                .collect { enabled ->
                    applyScreenshotProtection(enabled)
                }
        }
        setContent {
            KairoAppRoot(
                container = container,
                initialOpenQuickRecord = launchOpenQuickRecord,
                initialEditTransactionId = launchEditTransactionId,
                initialTab = launchInitialTab,
                initialOpenSmartInput = launchOpenSmartInput,
                initialReceiptImagePath = launchReceiptImagePath,
                forceBackgroundPrivacyBlur = isLeavingAppForRecents,
                onConsumeLaunchArgs = {
                    launchOpenQuickRecord = false
                    launchEditTransactionId = null
                    launchInitialTab = null
                    launchOpenSmartInput = false
                    launchReceiptImagePath = null
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        isLeavingAppForRecents = false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        isLeavingAppForRecents = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseLaunchIntent(intent)
    }

    private fun parseLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val editId = intent.getLongExtra(IntentConstants.EXTRA_EDIT_TRANSACTION_ID, -1L)
        if (editId > 0L) {
            launchEditTransactionId = editId
        }
        val openQuick = intent.getBooleanExtra(IntentConstants.EXTRA_OPEN_QUICK_RECORD, false) ||
            intent.action == IntentConstants.ACTION_ADD_RECORD
        if (openQuick) {
            launchOpenQuickRecord = true
        }
        if (intent.hasExtra(IntentConstants.EXTRA_INITIAL_TAB)) {
            launchInitialTab = intent.getIntExtra(IntentConstants.EXTRA_INITIAL_TAB, 0)
        }
        if (intent.getBooleanExtra(IntentConstants.EXTRA_OPEN_SMART_INPUT, false)) {
            launchOpenSmartInput = true
        }
        val receiptPath = intent.getStringExtra(IntentConstants.EXTRA_RECEIPT_IMAGE_PATH)
        if (!receiptPath.isNullOrBlank()) {
            launchReceiptImagePath = receiptPath
        }
    }

    private fun applyScreenshotProtection(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!enabled)
        }
    }
}
