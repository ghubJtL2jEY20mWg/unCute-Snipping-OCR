package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.capture.ScreenCapturePermissionActivity
import com.example.core.QuickActions
import com.example.overlay.OverlayService
import com.example.ui.MainViewModel
import com.example.ui.SnipTextScreen
import com.example.ui.theme.SnipTextTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.runOcrOnImageUri(uri)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        startOverlayIfPermitted()
    }

    private val saveSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.exportSettingsToUri(uri)
        }
    }

    private val restoreSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.importSettingsFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            SnipTextTheme {
                SnipTextScreen(
                    state = state,
                    onToggleService = {
                        if (state.isServiceRunning) {
                            OverlayService.stop(this)
                        } else {
                            ensureNotificationAndStart()
                        }
                    },
                    onRequestOverlay = { requestOverlayPermission() },
                    onRequestAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestCapture = {
                        if (!Settings.canDrawOverlays(this)) {
                            QuickActions.showBriefToast(this, getString(R.string.toast_need_overlay))
                        } else {
                            ScreenCapturePermissionActivity.launch(this)
                        }
                    },
                    onSnipNow = {
                        if (Settings.canDrawOverlays(this)) {
                            if (!state.isServiceRunning) OverlayService.start(this)
                            OverlayService.triggerSnip(this)
                        } else {
                            requestOverlayPermission()
                        }
                    },
                    onPopOverlay = {
                        if (Settings.canDrawOverlays(this)) {
                            val txt = state.editorText.ifBlank { getString(R.string.sandbox_sample) }
                            OverlayService.openResultOverlay(this, txt, "Overlay")
                        } else {
                            requestOverlayPermission()
                        }
                    },
                    onPickImage = {
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onRunSampleOcr = { viewModel.runSampleOcr() },
                    onSideChange = viewModel::setHandleSide,
                    onVisualWidthChange = viewModel::setVisualWidth,
                    onTriggerWidthChange = viewModel::setTriggerWidth,
                    onHeightChange = viewModel::setHandleHeight,
                    onOpacityChange = viewModel::setHandleOpacity,
                    onPosYChange = viewModel::setHandlePosY,
                    onTriggerColorChange = viewModel::setTriggerColor,
                    onCursorOffsetXChange = viewModel::setCursorOffsetX,
                    onCursorOffsetYChange = viewModel::setCursorOffsetY,
                    onCursorSpeedChange = viewModel::setCursorSpeed,
                    onOcrHoldMsChange = viewModel::setOcrHoldMs,
                    onTextSizeChange = viewModel::setTextSize,
                    onAutoUnloadChange = viewModel::setAutoUnload,
                    onCloseOnCopyShareChange = viewModel::setCloseOnCopyShare,
                    onSaveJson = {
                        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.US)
                            .format(java.util.Date())
                        saveSettingsLauncher.launch("unCute_Snipping_OCR_${stamp}.json")
                    },
                    onRestoreJson = {
                        restoreSettingsLauncher.launch(arrayOf("application/json", "*/*"))
                    },
                    onFreeRam = viewModel::releaseOcrMemory,
                    onEditorTextChange = viewModel::updateEditorText,
                    onToggleEditMode = viewModel::toggleEditMode,
                    onClearText = viewModel::clearText
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }

    private fun ensureNotificationAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startOverlayIfPermitted()
        }
    }

    private fun startOverlayIfPermitted() {
        if (Settings.canDrawOverlays(this)) {
            OverlayService.start(this)
        }
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }
}
