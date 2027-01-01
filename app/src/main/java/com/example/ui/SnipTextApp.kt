package com.example.ui

import android.util.TypedValue
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.core.HandleSide
import com.example.core.QuickActions
import com.example.overlay.SwipeSelectTextView

@Composable
fun SnipTextScreen(
    state: MainUiState,
    onToggleService: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestCapture: () -> Unit,
    onSnipNow: () -> Unit,
    onPopOverlay: () -> Unit,
    onPickImage: () -> Unit,
    onRunSampleOcr: () -> Unit,
    onSideChange: (HandleSide) -> Unit,
    onVisualWidthChange: (Int) -> Unit,
    onTriggerWidthChange: (Int) -> Unit,
    onHeightChange: (Int) -> Unit,
    onOpacityChange: (Int) -> Unit,
    onPosYChange: (Int) -> Unit,
    onTriggerColorChange: (Int) -> Unit,
    onCursorOffsetXChange: (Int) -> Unit,
    onCursorOffsetYChange: (Int) -> Unit,
    onCursorSpeedChange: (Int) -> Unit,
    onOcrHoldMsChange: (Int) -> Unit,
    onTextSizeChange: (Float) -> Unit,
    onAutoUnloadChange: (Boolean) -> Unit,
    onCloseOnCopyShareChange: (Boolean) -> Unit,
    onSaveJson: () -> Unit,
    onRestoreJson: () -> Unit,
    onFreeRam: () -> Unit,
    onEditorTextChange: (String) -> Unit,
    onToggleEditMode: () -> Unit,
    onClearText: () -> Unit
) {
    val context = LocalContext.current
    var swipedSelection by remember { mutableStateOf("") }
    val activeText = swipedSelection.ifEmpty { state.editorText }
    val cs = MaterialTheme.colorScheme

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // --- Compact Header Bar ---
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (state.isServiceRunning) cs.primary else cs.outline)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (state.isServiceRunning) stringResource(R.string.status_active) else stringResource(R.string.status_stopped),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.isServiceRunning) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    CompactActionChip(
                        label = stringResource(R.string.btn_snip_now),
                        iconRes = R.drawable.ic_snip,
                        onClick = onSnipNow,
                        testTag = "snip_now_button",
                        enabled = state.hasOverlayPermission
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = onToggleService,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(34.dp)
                            .testTag("toggle_service_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isServiceRunning) cs.surfaceVariant else cs.primary,
                            contentColor = if (state.isServiceRunning) cs.onSurface else cs.onPrimary
                        )
                    ) {
                        Text(
                            text = if (state.isServiceRunning) stringResource(R.string.btn_stop) else stringResource(R.string.btn_start),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // --- Permissions Card (tight 3-row checklist) ---
            DenseSectionCard(title = stringResource(R.string.section_permissions)) {
                PermissionRow(
                    label = stringResource(R.string.perm_overlay),
                    granted = state.hasOverlayPermission,
                    actionText = stringResource(R.string.btn_grant),
                    onClick = onRequestOverlay,
                    testTag = "grant_overlay_button"
                )
                HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), thickness = 0.5.dp)
                PermissionRow(
                    label = stringResource(R.string.perm_accessibility),
                    granted = state.isAccessibilityConnected,
                    actionText = stringResource(R.string.btn_enable),
                    onClick = onRequestAccessibility,
                    testTag = "grant_a11y_button"
                )
                HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), thickness = 0.5.dp)
                PermissionRow(
                    label = stringResource(R.string.perm_capture),
                    granted = state.hasSilentCapture,
                    actionText = stringResource(R.string.btn_capture),
                    onClick = onRequestCapture,
                    testTag = "grant_capture_button"
                )
            }

            // --- Resizable Edge Handle Card ---
            DenseSectionCard(title = stringResource(R.string.section_handle)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.label_side),
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.width(68.dp)
                    )
                    SideToggleChip(
                        label = stringResource(R.string.label_left),
                        selected = state.prefs.handleSide == HandleSide.LEFT,
                        onClick = { onSideChange(HandleSide.LEFT) },
                        testTag = "side_left_button",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    SideToggleChip(
                        label = stringResource(R.string.label_right),
                        selected = state.prefs.handleSide == HandleSide.RIGHT,
                        onClick = { onSideChange(HandleSide.RIGHT) },
                        testTag = "side_right_button",
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    // Live miniature preview of the handle thickness & length
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(34.dp)
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(cs.surfaceVariant)
                            .border(0.5.dp, cs.outline, MaterialTheme.shapes.extraSmall),
                        contentAlignment = if (state.prefs.handleSide == HandleSide.LEFT) {
                            Alignment.CenterStart
                        } else {
                            Alignment.CenterEnd
                        }
                    ) {
                        val trigW = (state.prefs.triggerWidthDp * 0.45f).coerceIn(1f, 22f).dp
                        val visW = (state.prefs.visualWidthDp * 0.45f).coerceIn(1f, 22f).dp
                        val previewH = (state.prefs.handleHeightDp * 0.11f).coerceIn(4f, 30f).dp
                        // Trigger hit area (borderless faint tint)
                        Box(
                            modifier = Modifier
                                .size(width = trigW, height = previewH)
                                .background(Color.White.copy(alpha = 0.16f))
                        )
                        // Visual bar (borderless)
                        Box(
                            modifier = Modifier
                                .size(width = visW, height = previewH)
                                .background(
                                    Color(state.prefs.triggerColorArgb)
                                        .copy(alpha = state.prefs.handleOpacityPct / 100f)
                                )
                        )
                    }
                }

                // Trigger zone color swatches
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Color",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.width(68.dp)
                    )
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        com.example.core.SnipPrefsState.TRIGGER_COLOR_PRESETS.forEach { argb ->
                            val selected = state.prefs.triggerColorArgb == argb
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (selected) 2.dp else 0.75.dp,
                                        color = if (selected) Color.White else cs.outline,
                                        shape = CircleShape
                                    )
                                    .clickable { onTriggerColorChange(argb) }
                                    .testTag("trigger_color_${Integer.toHexString(argb)}")
                            )
                        }
                    }
                }

                CompactSliderRow(
                    label = "Visual W",
                    valueText = "${state.prefs.visualWidthDp}dp",
                    value = state.prefs.visualWidthDp.toFloat(),
                    range = 1f..48f,
                    onValueChange = { onVisualWidthChange(it.toInt()) },
                    testTag = "visual_width_slider"
                )
                CompactSliderRow(
                    label = "Trigger W",
                    valueText = "${state.prefs.triggerWidthDp}dp",
                    value = state.prefs.triggerWidthDp.toFloat(),
                    range = 1f..48f,
                    onValueChange = { onTriggerWidthChange(it.toInt()) },
                    testTag = "trigger_width_slider"
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_length),
                    valueText = "${state.prefs.handleHeightDp}dp",
                    value = state.prefs.handleHeightDp.toFloat(),
                    range = 1f..280f,
                    onValueChange = { onHeightChange(it.toInt()) },
                    testTag = "handle_length_slider"
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_opacity),
                    valueText = "${state.prefs.handleOpacityPct}%",
                    value = state.prefs.handleOpacityPct.toFloat(),
                    range = 10f..100f,
                    onValueChange = { onOpacityChange(it.toInt()) },
                    testTag = "handle_opacity_slider"
                )
                CompactSliderRow(
                    label = stringResource(R.string.label_pos_y),
                    valueText = "${state.prefs.handlePosYPct}%",
                    value = state.prefs.handlePosYPct.toFloat(),
                    range = 5f..90f,
                    onValueChange = { onPosYChange(it.toInt()) },
                    testTag = "handle_posy_slider"
                )
                CompactSliderRow(
                    label = "Offset X",
                    valueText = "${state.prefs.cursorOffsetXDp}dp",
                    value = state.prefs.cursorOffsetXDp.toFloat(),
                    range = -120f..120f,
                    onValueChange = { onCursorOffsetXChange(it.toInt()) },
                    testTag = "cursor_offset_x_slider"
                )
                CompactSliderRow(
                    label = "Offset Y",
                    valueText = "${state.prefs.cursorOffsetYDp}dp",
                    value = state.prefs.cursorOffsetYDp.toFloat(),
                    range = -120f..120f,
                    onValueChange = { onCursorOffsetYChange(it.toInt()) },
                    testTag = "cursor_offset_y_slider"
                )
                CompactSliderRow(
                    label = "Speed",
                    valueText = "${state.prefs.cursorSpeedPct}%",
                    value = state.prefs.cursorSpeedPct.toFloat(),
                    range = 25f..300f,
                    onValueChange = { onCursorSpeedChange(it.toInt()) },
                    testTag = "cursor_speed_slider"
                )
                CompactSliderRow(
                    label = "Hold OCR",
                    valueText = "${state.prefs.ocrHoldMs}ms",
                    value = state.prefs.ocrHoldMs.toFloat(),
                    range = 300f..1600f,
                    onValueChange = { onOcrHoldMsChange(it.toInt()) },
                    testTag = "ocr_hold_ms_slider"
                )

                HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Close on Copy/Share",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = state.prefs.closeOnCopyShare,
                        onCheckedChange = onCloseOnCopyShareChange,
                        modifier = Modifier.testTag("close_on_copy_share_switch")
                    )
                }

                HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.label_auto_unload),
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onFreeRam,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(28.dp)
                            .testTag("free_ram_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        border = BorderStroke(0.5.dp, cs.outline),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = stringResource(R.string.btn_release_ram),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Switch(
                        checked = state.prefs.autoUnloadOcr,
                        onCheckedChange = onAutoUnloadChange,
                        modifier = Modifier.testTag("auto_unload_switch")
                    )
                }

                HorizontalDivider(color = cs.outline.copy(alpha = 0.5f), thickness = 0.5.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveJson,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .height(28.dp)
                            .testTag("save_json_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        border = BorderStroke(0.5.dp, cs.outline),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = "Save JSON",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface
                        )
                    }
                    OutlinedButton(
                        onClick = onRestoreJson,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .height(28.dp)
                            .testTag("restore_json_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        border = BorderStroke(0.5.dp, cs.outline),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = "Restore JSON",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurface
                        )
                    }
                }
            }

            // --- Test OCR & Last Capture Card ---
            DenseSectionCard(
                title = stringResource(R.string.section_sandbox),
                trailingBadge = state.statusBadge
            ) {
                // Reserved 2dp progress bar — zero height jump while OCR runs
                if (state.isOcrRunning) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = cs.primary,
                        trackColor = cs.surfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(2.dp))
                }

                // Compact button row: Image OCR | Test Sample | Pop Overlay
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactActionChip(
                        label = stringResource(R.string.btn_pick_image),
                        iconRes = R.drawable.ic_image,
                        onClick = onPickImage,
                        testTag = "pick_image_button",
                        modifier = Modifier.weight(1f)
                    )
                    CompactActionChip(
                        label = "Sample OCR",
                        iconRes = R.drawable.ic_snip,
                        onClick = onRunSampleOcr,
                        testTag = "sample_ocr_button",
                        modifier = Modifier.weight(1f)
                    )
                    CompactActionChip(
                        label = "Overlay",
                        iconRes = R.drawable.ic_edit,
                        onClick = onPopOverlay,
                        testTag = "pop_overlay_button",
                        enabled = state.hasOverlayPermission,
                        modifier = Modifier.weight(0.9f)
                    )
                }

                // Font size slider synced with floating overlay
                CompactSliderRow(
                    label = stringResource(R.string.label_text_size),
                    valueText = "${state.prefs.textSizeSp.toInt()}sp",
                    value = state.prefs.textSizeSp,
                    range = 10f..30f,
                    onValueChange = onTextSizeChange,
                    testTag = "font_size_slider"
                )

                // Stable-height text box: Swipe-to-copy OR Edit with edge-to-edge 1dp white border
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .background(cs.background)
                        .border(1.dp, Color.White)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    if (state.isEditMode) {
                        BasicTextField(
                            value = state.editorText,
                            onValueChange = onEditorTextChange,
                            textStyle = TextStyle(
                                color = cs.onBackground,
                                fontSize = state.prefs.textSizeSp.sp,
                                lineHeight = (state.prefs.textSizeSp * 1.25f).sp
                            ),
                            cursorBrush = SolidColor(cs.primary),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("capture_editor_input"),
                            decorationBox = { inner ->
                                if (state.editorText.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.hint_capture),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                                inner()
                            }
                        )
                    } else {
                        val textColorInt = cs.onBackground.toArgb()
                        val hintColorInt = cs.onSurfaceVariant.toArgb()
                        val hintStr = stringResource(R.string.hint_capture)
                        AndroidView(
                            factory = { ctx ->
                                val tv = SwipeSelectTextView(ctx).apply {
                                    hint = hintStr
                                    setHintTextColor(hintColorInt)
                                    setTextColor(textColorInt)
                                    onSelectionChanged = { swipedSelection = it }
                                }
                                android.widget.ScrollView(ctx).apply {
                                    tag = tv
                                    isVerticalScrollBarEnabled = true
                                    addView(
                                        tv,
                                        android.widget.FrameLayout.LayoutParams(
                                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT
                                        )
                                    )
                                }
                            },
                            update = { scroll ->
                                val view = scroll.tag as SwipeSelectTextView
                                if (view.getPlainText() != state.editorText) {
                                    view.setPlainText(state.editorText)
                                }
                                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, state.prefs.textSizeSp)
                                view.setTextColor(textColorInt)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("swipe_preview_view")
                        )
                    }
                }

                // Compact single-row text actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    IconAction(
                        iconRes = if (state.isEditMode) R.drawable.ic_swipe else R.drawable.ic_edit,
                        cdRes = R.string.cd_toggle_edit,
                        tint = if (state.isEditMode) cs.primary else cs.onSurface,
                        onClick = {
                            swipedSelection = ""
                            onToggleEditMode()
                        },
                        testTag = "toggle_edit_button"
                    )
                    IconAction(
                        iconRes = R.drawable.ic_select_all,
                        cdRes = R.string.cd_select_all_copy,
                        tint = cs.onSurface,
                        onClick = { QuickActions.copyToClipboard(context, state.editorText) },
                        testTag = "select_all_copy_button"
                    )
                    IconAction(
                        iconRes = R.drawable.ic_copy,
                        cdRes = R.string.cd_copy,
                        tint = cs.primary,
                        onClick = { QuickActions.copyToClipboard(context, activeText) },
                        testTag = "copy_button"
                    )
                    IconAction(
                        iconRes = R.drawable.ic_share,
                        cdRes = R.string.cd_share,
                        tint = cs.onSurface,
                        onClick = { QuickActions.shareText(context, activeText) },
                        testTag = "share_button"
                    )
                    IconAction(
                        iconRes = R.drawable.ic_search,
                        cdRes = R.string.cd_search,
                        tint = cs.onSurface,
                        onClick = { QuickActions.searchGoogle(context, activeText) },
                        testTag = "search_google_button"
                    )
                    IconAction(
                        iconRes = R.drawable.ic_clear,
                        cdRes = R.string.cd_clear,
                        tint = cs.onSurfaceVariant,
                        onClick = {
                            swipedSelection = ""
                            onClearText()
                        },
                        testTag = "clear_text_button"
                    )
                }
            }
        }
    }
}

@Composable
private fun DenseSectionCard(
    title: String,
    trailingBadge: String? = null,
    content: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (!trailingBadge.isNullOrEmpty()) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun PermissionRow(
    label: String,
    granted: Boolean,
    actionText: String,
    onClick: () -> Unit,
    testTag: String
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (granted) cs.primary else cs.outline)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurface,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (granted) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = stringResource(R.string.btn_ready),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary
                )
            }
        } else {
            OutlinedButton(
                onClick = onClick,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .height(28.dp)
                    .testTag(testTag),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(0.75.dp, cs.primary)
            ) {
                Text(
                    text = actionText,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary
                )
            }
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(68.dp),
            maxLines = 1
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = cs.primary,
                activeTrackColor = cs.primary,
                inactiveTrackColor = cs.surfaceVariant
            ),
            modifier = Modifier
                .weight(1f)
                .height(30.dp)
                .testTag(testTag)
        )
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelSmall,
            color = cs.onSurface,
            modifier = Modifier.width(40.dp),
            maxLines = 1
        )
    }
}

@Composable
private fun SideToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(28.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = if (selected) cs.primaryContainer else cs.surfaceVariant,
        border = BorderStroke(0.75.dp, if (selected) cs.primary else cs.outline)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun CompactActionChip(
    label: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(30.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
        shape = MaterialTheme.shapes.small,
        color = if (enabled) cs.surfaceVariant else cs.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(0.5.dp, cs.outline)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = if (enabled) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) cs.onSurface else cs.onSurfaceVariant.copy(alpha = 0.5f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun IconAction(
    @DrawableRes iconRes: Int,
    @StringRes cdRes: Int,
    tint: Color,
    onClick: () -> Unit,
    testTag: String
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = stringResource(cdRes),
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}
