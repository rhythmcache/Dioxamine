package io.github.rhythmcache.dioxamine.scrcpy

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.HidKeyCodes
import io.github.rhythmcache.dioxamine.adb.builtin.touchpad.VirtualKeyboardHelper
import io.github.rhythmcache.dioxamine.core.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
private fun FloatingVerticalNavBar(
    modifier: Modifier = Modifier,
    onNavBack: () -> Unit,
    onNavHome: () -> Unit,
    onNavRecents: () -> Unit
) {
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Surface(
        modifier = modifier
            .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    offsetX += dragAmount.x
                    offsetY += dragAmount.y
                }
            },
        shape = RoundedCornerShape(20.dp),
        color = Color.Black.copy(alpha = 0.75f),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = onNavBack,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_nav_back),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onNavHome,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.RadioButtonUnchecked,
                    contentDescription = stringResource(R.string.cd_nav_home),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(
                onClick = onNavRecents,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CropSquare,
                    contentDescription = stringResource(R.string.cd_nav_recents),
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ScrcpyVideoPlayer(
    modifier: Modifier,
    session: ScrcpySession? = null,
    videoWidth: Int?,
    videoHeight: Int?,
    isFullScreen: Boolean,
    showFloatingNav: Boolean,
    onToggleFloatingNav: () -> Unit = {},
    showTouchpadOverlay: Boolean = false,
    onToggleTouchpadOverlay: () -> Unit = {},
    showKeyboard: Boolean = false,
    onToggleKeyboard: (Boolean) -> Unit = {},
    bindVolumeKeys: Boolean,
    videoSourceIsCamera: Boolean,
    torchOn: Boolean,
    isRecording: Boolean,
    canRecord: Boolean,
    onToggleRecord: () -> Unit,
    onToggleTorch: () -> Unit,
    onToggleFullScreen: () -> Unit,
    onRotateDevice: () -> Unit,
    onPasteClipboard: (() -> Unit)? = null,
    onStop: () -> Unit,
    onNavBack: () -> Unit,
    onNavHome: () -> Unit,
    onNavRecents: () -> Unit,
    onKeyEvent: (action: Int, keyCode: Int) -> Unit,
    onTouchEvent: (action: Int, pointerId: Long, x: Float, y: Float, vw: Int, vh: Int) -> Unit,
    onSurfaceCreated: (SurfaceHolder) -> Unit,
    onSurfaceDestroyed: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    val flashAlpha = remember { Animatable(0f) }

    fun captureScreenshot() {
        val sv = surfaceViewRef ?: return
        if (!sv.holder.surface.isValid || sv.width <= 0 || sv.height <= 0) {
            Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
            return
        }

        coroutineScope.launch {
            flashAlpha.snapTo(0.7f)
            flashAlpha.animateTo(0f, animationSpec = tween(durationMillis = 250))
        }

        val width = sv.width
        val height = sv.height
        val bitmap = runCatching {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        }.getOrNull()

        if (bitmap == null) {
            Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
            return
        }

        val handler = Handler(Looper.getMainLooper())
        try {
            PixelCopy.request(sv, bitmap, { copyResult ->
                if (copyResult == PixelCopy.SUCCESS) {
                    RecordingsManager.ioScope.launch {
                        try {
                            val savedFile = RecordingsManager.saveScreenshot(context, bitmap)
                            withContext(Dispatchers.Main) {
                                if (savedFile != null) {
                                    Toast.makeText(context, R.string.scrcpy_screenshot_saved, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
                                }
                            }
                        } catch (e: CancellationException) {
                            AppLogger.i("SCRCPY_CLIENT", "Screenshot capture coroutine cancelled")
                            throw e
                        } catch (e: Exception) {
                            AppLogger.e("SCRCPY_CLIENT", "Failed to save screenshot: ${e.message}", e)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    }
                } else {
                    bitmap.recycle()
                    Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
                }
            }, handler)
        } catch (e: Exception) {
            bitmap.recycle()
            AppLogger.e("SCRCPY_CLIENT", "PixelCopy failed: ${e.message}", e)
            Toast.makeText(context, R.string.scrcpy_screenshot_failed, Toast.LENGTH_SHORT).show()
        }
    }

    val focusRequester = remember { FocusRequester() }
    val keyboardFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val isImeVisible = WindowInsets.isImeVisible
    var imeBuffer by remember { mutableStateOf(TextFieldValue("  ", selection = TextRange(2))) }

    var controlsExpanded by remember { mutableStateOf(false) }
    var overlayRectInRoot by remember { mutableStateOf(Rect.Zero) }
    var videoPositionInRoot by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(showTouchpadOverlay, videoSourceIsCamera) {
        if (showTouchpadOverlay && !videoSourceIsCamera) {
            session?.ensureUhidDevices()
        } else {
            overlayRectInRoot = Rect.Zero
        }
    }

    var imeWasVisible by remember { mutableStateOf(false) }
    LaunchedEffect(isImeVisible) {
        if (isImeVisible) {
            imeWasVisible = true
        } else if (imeWasVisible) {
            imeWasVisible = false
            if (showKeyboard) {
                onToggleKeyboard(false)
            }
        }
    }

    LaunchedEffect(showKeyboard, videoSourceIsCamera) {
        if (showKeyboard && !videoSourceIsCamera) {
            session?.ensureUhidDevices()
            runCatching { keyboardFocusRequester.requestFocus() }
            keyboardController?.show()
        } else {
            keyboardController?.hide()
        }
    }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    BoxWithConstraints(
        modifier = modifier
            .focusRequester(focusRequester)
            .focusTarget()
            .onPreviewKeyEvent { keyEvent ->
                if (bindVolumeKeys && !videoSourceIsCamera) {
                    val nativeEvent = keyEvent.nativeKeyEvent
                    val keyCode = nativeEvent.keyCode
                    if (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                        keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                        keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
                    ) {
                        val action = when (nativeEvent.action) {
                            KeyEvent.ACTION_DOWN -> 0
                            KeyEvent.ACTION_UP -> 1
                            else -> -1
                        }
                        if (action != -1) {
                            onKeyEvent(action, keyCode)
                        }
                        return@onPreviewKeyEvent true
                    }
                }
                false
            },
        contentAlignment = Alignment.Center
    ) {
        // Always-composed invisible text field to intercept keyboard input and map to HID keystrokes
        BasicTextField(
            value = imeBuffer,
            onValueChange = { newBuffer ->
                imeBuffer = session?.let {
                    VirtualKeyboardHelper.handleImeValueChange(newBuffer, "  ", it)
                } ?: TextFieldValue("  ", selection = TextRange(2))
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(keyboardFocusRequester)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.Enter, Key.NumPadEnter -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_ENTER)
                                true
                            }
                            Key.Tab -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_TAB)
                                true
                            }
                            Key.Escape -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_ESC)
                                true
                            }
                            Key.DirectionLeft -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_LEFT)
                                true
                            }
                            Key.DirectionRight -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_RIGHT)
                                true
                            }
                            Key.DirectionUp -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_UP)
                                true
                            }
                            Key.DirectionDown -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_DOWN)
                                true
                            }
                            Key.Delete -> {
                                session?.sendKeyStroke(HidKeyCodes.KEY_DELETE)
                                true
                            }
                            else -> false
                        }
                    } else false
                },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
                imeAction = ImeAction.None
            ),
            singleLine = true
        )
        val hasDimensions = videoWidth != null && videoHeight != null && videoWidth > 0 && videoHeight > 0
        val videoRatio = if (hasDimensions) {
            (videoWidth.toFloat() / maxOf(videoHeight, 1).toFloat()).coerceIn(0.2f, 5.0f)
        } else {
            16f / 9f
        }
        val containerRatio = if (maxHeight.value > 0f) (maxWidth / maxHeight).coerceIn(0.05f, 20f) else 1f

        val playerModifier = if (videoRatio > containerRatio) {
            Modifier.fillMaxWidth().aspectRatio(videoRatio)
        } else {
            Modifier.fillMaxHeight().aspectRatio(videoRatio)
        }

        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    surfaceViewRef = this
                    keepScreenOn = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    if (bindVolumeKeys && !videoSourceIsCamera) {
                        requestFocus()
                    }
                    setOnKeyListener { _, keyCode, event ->
                        if (bindVolumeKeys && !videoSourceIsCamera && (keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                                               keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                                               keyCode == KeyEvent.KEYCODE_VOLUME_MUTE)) {
                            val action = when (event.action) {
                                KeyEvent.ACTION_DOWN -> 0
                                KeyEvent.ACTION_UP -> 1
                                else -> -1
                            }
                            if (action != -1) {
                                onKeyEvent(action, keyCode)
                            }
                            true
                        } else {
                            false
                        }
                    }
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            surfaceViewRef = this@apply
                            onSurfaceCreated(holder)
                        }
                        override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, height: Int) {}
                        override fun surfaceDestroyed(h: SurfaceHolder) {
                            surfaceViewRef = null
                            onSurfaceDestroyed()
                        }
                    })
                }
            },
            update = { /* view identity persists across recompositions */ },
            modifier = playerModifier
        )

        if (flashAlpha.value > 0f) {
            Box(
                modifier = playerModifier
                    .background(Color.White.copy(alpha = flashAlpha.value))
            )
        }

        if (!hasDimensions) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center),
                color = Color.White
            )
        }

        var playerWidth by remember { mutableIntStateOf(0) }
        var playerHeight by remember { mutableIntStateOf(0) }

        Box(
            modifier = playerModifier
                .onSizeChanged {
                    playerWidth = it.width
                    playerHeight = it.height
                }
                .onGloballyPositioned {
                    videoPositionInRoot = it.positionInRoot()
                }
                .pointerInteropFilter { event ->
                    if (videoSourceIsCamera) return@pointerInteropFilter false
                    val touchInRoot = Offset(event.x, event.y) + videoPositionInRoot
                    if (showTouchpadOverlay && overlayRectInRoot.contains(touchInRoot)) {
                        return@pointerInteropFilter false
                    }
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                            val idx = event.actionIndex
                            onTouchEvent(0, event.getPointerId(idx).toLong(), event.getX(idx), event.getY(idx), playerWidth, playerHeight)
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                            val idx = event.actionIndex
                            onTouchEvent(1, event.getPointerId(idx).toLong(), event.getX(idx), event.getY(idx), playerWidth, playerHeight)
                        }
                        MotionEvent.ACTION_MOVE -> {
                            for (i in 0 until event.pointerCount) {
                                onTouchEvent(2, event.getPointerId(i).toLong(), event.getX(i), event.getY(i), playerWidth, playerHeight)
                            }
                        }
                        MotionEvent.ACTION_CANCEL -> {
                            for (i in 0 until event.pointerCount) {
                                onTouchEvent(1, event.getPointerId(i).toLong(), event.getX(i), event.getY(i), playerWidth, playerHeight)
                            }
                        }
                    }
                    true
                }
        )

        // Floating Draggable & Edge-Aware Sticky Controls
        val density = LocalDensity.current
        val buttonSizePx = with(density) { 48.dp.toPx() }
        val paddingPx = with(density) { 12.dp.toPx() }
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val topInsetPx = if (isFullScreen) {
            with(density) { WindowInsets.statusBars.asPaddingValues().calculateTopPadding().toPx() }
        } else 0f

        val minX = paddingPx
        val maxX = maxOf(minX, containerWidthPx - buttonSizePx - paddingPx)
        val minY = topInsetPx + paddingPx
        val maxY = maxOf(minY, containerHeightPx - buttonSizePx - paddingPx)

        var normX by rememberSaveable { mutableFloatStateOf(1f) }
        var normY by rememberSaveable { mutableFloatStateOf(0f) }

        val animNormX = remember { Animatable(normX) }
        val animNormY = remember { Animatable(normY) }

        LaunchedEffect(normX, normY) {
            if (!animNormX.isRunning && animNormX.targetValue != normX) {
                animNormX.snapTo(normX)
            }
            if (!animNormY.isRunning && animNormY.targetValue != normY) {
                animNormY.snapTo(normY)
            }
        }

        var layoutWidth by remember { mutableIntStateOf(0) }
        var layoutHeight by remember { mutableIntStateOf(0) }

        val side = remember(animNormX.value, animNormY.value) {
            val curX = animNormX.value
            val curY = animNormY.value
            val distLeft = curX
            val distRight = 1f - curX
            val distTop = curY
            val distBottom = 1f - curY
            val minDist = minOf(distRight, distLeft, distTop, distBottom)
            when (minDist) {
                distRight -> ControlSide.RIGHT
                distLeft -> ControlSide.LEFT
                distTop -> ControlSide.TOP
                else -> ControlSide.BOTTOM
            }
        }

        val arrowIcon = when (side) {
            ControlSide.TOP -> if (controlsExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown
            ControlSide.BOTTOM -> if (controlsExpanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp
            ControlSide.LEFT -> if (controlsExpanded) Icons.AutoMirrored.Filled.KeyboardArrowLeft else Icons.AutoMirrored.Filled.KeyboardArrowRight
            ControlSide.RIGHT -> if (controlsExpanded) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft
        }

        val maxItems = if (maxWidth >= 580.dp) 9 else 5
        val isAlignedEnd = side == ControlSide.RIGHT || (animNormX.value > 0.5f && (side == ControlSide.TOP || side == ControlSide.BOTTOM))
        val flowArrangement = Arrangement.spacedBy(8.dp, if (isAlignedEnd) Alignment.End else Alignment.Start)

        val actionButtons = @Composable {
            FlowRow(
                modifier = Modifier.widthIn(max = (maxWidth - 80.dp).coerceAtLeast(180.dp)),
                maxItemsInEachRow = maxItems,
                horizontalArrangement = flowArrangement,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (canRecord) {
                    IconButton(
                        onClick = onToggleRecord,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (isRecording) Color.Red.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.6f)
                        )
                    ) {
                        Icon(
                            if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                            contentDescription = stringResource(if (isRecording) R.string.scrcpy_recording_stopped else R.string.scrcpy_recording_started),
                            tint = if (isRecording) Color.White else Color.Red
                        )
                    }
                }
                IconButton(
                    onClick = { captureScreenshot() },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        Icons.Filled.PhotoCamera,
                        contentDescription = stringResource(R.string.cd_take_screenshot),
                        tint = Color.White
                    )
                }
                if (videoSourceIsCamera) {
                    IconButton(
                        onClick = onToggleTorch,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                            contentDescription = stringResource(R.string.cd_toggle_torch),
                            tint = if (torchOn) Color.Yellow else Color.White
                        )
                    }
                }
                if (!videoSourceIsCamera) {
                    IconButton(
                        onClick = onRotateDevice,
                        colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                    ) {
                        Icon(
                            Icons.Filled.ScreenRotation,
                            contentDescription = stringResource(R.string.cd_rotate_device),
                            tint = Color.White
                        )
                    }
                    if (onPasteClipboard != null) {
                        IconButton(
                            onClick = onPasteClipboard,
                            colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                        ) {
                            Icon(
                                Icons.Filled.ContentPaste,
                                contentDescription = stringResource(R.string.cd_paste_clipboard),
                                tint = Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = onToggleFloatingNav,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (showFloatingNav) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            } else {
                                Color.Black.copy(alpha = 0.6f)
                            }
                        )
                    ) {
                        Icon(
                            Icons.Filled.Navigation,
                            contentDescription = stringResource(R.string.display_floating_nav_title),
                            tint = if (showFloatingNav) MaterialTheme.colorScheme.onPrimary else Color.White
                        )
                    }
                    IconButton(
                        onClick = onToggleTouchpadOverlay,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (showTouchpadOverlay) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            } else {
                                Color.Black.copy(alpha = 0.6f)
                            }
                        )
                    ) {
                        Icon(
                            Icons.Filled.TouchApp,
                            contentDescription = stringResource(R.string.tab_touchpad),
                            tint = if (showTouchpadOverlay) MaterialTheme.colorScheme.onPrimary else Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            onToggleKeyboard(!showKeyboard)
                        },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (showKeyboard || isImeVisible) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                            } else {
                                Color.Black.copy(alpha = 0.6f)
                            }
                        )
                    ) {
                        Icon(
                            Icons.Filled.Keyboard,
                            contentDescription = stringResource(R.string.tab_keyboard),
                            tint = if (showKeyboard || isImeVisible) MaterialTheme.colorScheme.onPrimary else Color.White
                        )
                    }
                }
                IconButton(
                    onClick = onToggleFullScreen,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        if (isFullScreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        contentDescription = stringResource(R.string.cd_toggle_fullscreen),
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = onStop,
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_stop_mirroring), tint = Color.White)
                }
            }
        }

        val currentSpanX by rememberUpdatedState(maxX - minX)
        val currentSpanY by rememberUpdatedState(maxY - minY)

        fun snapToNearestEdge() {
            val curX = animNormX.value
            val curY = animNormY.value

            val distLeft = curX
            val distRight = 1f - curX
            val distTop = curY
            val distBottom = 1f - curY

            val minDist = minOf(distLeft, distRight, distTop, distBottom)

            val targetX: Float
            val targetY: Float

            when (minDist) {
                distLeft -> {
                    targetX = 0f
                    targetY = curY
                }
                distRight -> {
                    targetX = 1f
                    targetY = curY
                }
                distTop -> {
                    targetX = curX
                    targetY = 0f
                }
                else -> {
                    targetX = curX
                    targetY = 1f
                }
            }

            normX = targetX
            normY = targetY

            coroutineScope.launch {
                animNormX.animateTo(
                    targetValue = targetX,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
            coroutineScope.launch {
                animNormY.animateTo(
                    targetValue = targetY,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }

        val arrowButton = @Composable {
            Box(
                modifier = Modifier.pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = {
                            controlsExpanded = false
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            if (currentSpanX > 0f) {
                                val nextX = (animNormX.value + dragAmount.x / currentSpanX).coerceIn(0f, 1f)
                                coroutineScope.launch { animNormX.snapTo(nextX) }
                            }
                            if (currentSpanY > 0f) {
                                val nextY = (animNormY.value + dragAmount.y / currentSpanY).coerceIn(0f, 1f)
                                coroutineScope.launch { animNormY.snapTo(nextY) }
                            }
                        },
                        onDragEnd = {
                            snapToNearestEdge()
                        },
                        onDragCancel = {
                            snapToNearestEdge()
                        }
                    )
                }
            ) {
                IconButton(
                    onClick = { controlsExpanded = !controlsExpanded },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = arrowIcon,
                        contentDescription = stringResource(
                            if (controlsExpanded) R.string.cd_collapse_controls else R.string.cd_expand_controls
                        ),
                        tint = Color.White
                    )
                }
            }
        }

        val layoutOffsetModifier = Modifier.offset {
            val effW = if (layoutWidth > 0) layoutWidth else buttonSizePx.roundToInt()
            val effH = if (layoutHeight > 0) layoutHeight else buttonSizePx.roundToInt()

            val curOffsetX = minX + animNormX.value * (maxX - minX)
            val curOffsetY = minY + animNormY.value * (maxY - minY)

            val x = when (side) {
                ControlSide.RIGHT -> {
                    val extraW = maxOf(0, effW - buttonSizePx.roundToInt())
                    maxOf(paddingPx.roundToInt(), (curOffsetX - extraW).roundToInt())
                }
                ControlSide.LEFT -> {
                    val maxXInt = maxOf(paddingPx.roundToInt(), (containerWidthPx - effW - paddingPx).roundToInt())
                    minOf(curOffsetX.roundToInt(), maxXInt)
                }
                ControlSide.TOP, ControlSide.BOTTOM -> {
                    val maxXInt = maxOf(paddingPx.roundToInt(), (containerWidthPx - effW - paddingPx).roundToInt())
                    curOffsetX.roundToInt().coerceIn(paddingPx.roundToInt(), maxXInt)
                }
            }

            val y = when (side) {
                ControlSide.BOTTOM -> {
                    val extraH = maxOf(0, effH - buttonSizePx.roundToInt())
                    maxOf((topInsetPx + paddingPx).roundToInt(), (curOffsetY - extraH).roundToInt())
                }
                ControlSide.TOP -> {
                    val maxYInt = maxOf((topInsetPx + paddingPx).roundToInt(), (containerHeightPx - effH - paddingPx).roundToInt())
                    minOf(curOffsetY.roundToInt(), maxYInt)
                }
                ControlSide.LEFT, ControlSide.RIGHT -> {
                    val maxYInt = maxOf((topInsetPx + paddingPx).roundToInt(), (containerHeightPx - effH - paddingPx).roundToInt())
                    curOffsetY.roundToInt().coerceIn((topInsetPx + paddingPx).roundToInt(), maxYInt)
                }
            }

            IntOffset(x, y)
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .then(layoutOffsetModifier)
                .zIndex(10f)
                .onSizeChanged {
                    layoutWidth = it.width
                    layoutHeight = it.height
                }
        ) {
            when (side) {
                ControlSide.LEFT -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        arrowButton()
                        AnimatedVisibility(
                            visible = controlsExpanded,
                            enter = fadeIn() + expandIn(expandFrom = Alignment.CenterStart),
                            exit = fadeOut() + shrinkOut(shrinkTowards = Alignment.CenterStart)
                        ) {
                            actionButtons()
                        }
                    }
                }
                ControlSide.RIGHT -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedVisibility(
                            visible = controlsExpanded,
                            enter = fadeIn() + expandIn(expandFrom = Alignment.CenterEnd),
                            exit = fadeOut() + shrinkOut(shrinkTowards = Alignment.CenterEnd)
                        ) {
                            actionButtons()
                        }
                        arrowButton()
                    }
                }
                ControlSide.TOP -> {
                    Column(
                        horizontalAlignment = if (animNormX.value > 0.5f) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        arrowButton()
                        AnimatedVisibility(
                            visible = controlsExpanded,
                            enter = fadeIn() + expandIn(expandFrom = if (animNormX.value > 0.5f) Alignment.TopEnd else Alignment.TopStart),
                            exit = fadeOut() + shrinkOut(shrinkTowards = if (animNormX.value > 0.5f) Alignment.TopEnd else Alignment.TopStart)
                        ) {
                            actionButtons()
                        }
                    }
                }
                ControlSide.BOTTOM -> {
                    Column(
                        horizontalAlignment = if (animNormX.value > 0.5f) Alignment.End else Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AnimatedVisibility(
                            visible = controlsExpanded,
                            enter = fadeIn() + expandIn(expandFrom = if (animNormX.value > 0.5f) Alignment.BottomEnd else Alignment.BottomStart),
                            exit = fadeOut() + shrinkOut(shrinkTowards = if (animNormX.value > 0.5f) Alignment.BottomEnd else Alignment.BottomStart)
                        ) {
                            actionButtons()
                        }
                        arrowButton()
                    }
                }
            }
        }

        if (showFloatingNav && !videoSourceIsCamera) {
            FloatingVerticalNavBar(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(16.dp),
                onNavBack = onNavBack,
                onNavHome = onNavHome,
                onNavRecents = onNavRecents
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(15f)
        ) {
            val density = LocalDensity.current
            val parentW = with(density) { maxWidth.toPx() }
            val parentH = with(density) { maxHeight.toPx() }
            val minW = with(density) { 220.dp.toPx() }
            val minH = with(density) { 160.dp.toPx() }

            val imeBottomPx = WindowInsets.ime.getBottom(density).toFloat()

            if (parentW > 0f && parentH > 0f) {
                var winW by rememberSaveable { mutableFloatStateOf(with(density) { 320.dp.toPx() }) }
                var winH by rememberSaveable { mutableFloatStateOf(with(density) { 230.dp.toPx() }) }
                var offX by rememberSaveable { mutableFloatStateOf((parentW - winW - 24f).coerceAtLeast(0f)) }
                var offY by rememberSaveable { mutableFloatStateOf((parentH - winH - 24f).coerceAtLeast(0f)) }
                var prevParentW by rememberSaveable { mutableFloatStateOf(parentW) }
                var prevParentH by rememberSaveable { mutableFloatStateOf(parentH) }

                // Clamp size and saved offset when parent changes (rotation), preserving proportional screen placement
                LaunchedEffect(parentW, parentH) {
                    if (prevParentW > 0f && prevParentH > 0f && (prevParentW != parentW || prevParentH != parentH)) {
                        val oldW = winW
                        val oldH = winH
                        val relX = (offX / (prevParentW - oldW).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val relY = (offY / (prevParentH - oldH).coerceAtLeast(1f)).coerceIn(0f, 1f)
                        winW = winW.coerceIn(minW, parentW.coerceAtLeast(minW))
                        winH = winH.coerceIn(minH, parentH.coerceAtLeast(minH))
                        offX = (relX * (parentW - winW).coerceAtLeast(0f)).coerceIn(0f, (parentW - winW).coerceAtLeast(0f))
                        offY = (relY * (parentH - winH).coerceAtLeast(0f)).coerceIn(0f, (parentH - winH).coerceAtLeast(0f))
                    } else {
                        winW = winW.coerceIn(minW, parentW.coerceAtLeast(minW))
                        winH = winH.coerceIn(minH, parentH.coerceAtLeast(minH))
                        offX = offX.coerceIn(0f, (parentW - winW).coerceAtLeast(0f))
                        offY = offY.coerceIn(0f, (parentH - winH).coerceAtLeast(0f))
                    }
                    prevParentW = parentW
                    prevParentH = parentH
                }

                // Display offset: temporarily lift above the soft keyboard without altering saved offY
                val shownOffY = offY.coerceAtMost((parentH - winH - imeBottomPx).coerceAtLeast(0f))
                val displayOffX = offX.coerceIn(0f, (parentW - winW).coerceAtLeast(0f))
                val displayOffY = shownOffY.coerceIn(0f, (parentH - winH).coerceAtLeast(0f))

                val currentParentW by rememberUpdatedState(parentW)
                val currentParentH by rememberUpdatedState(parentH)
                val currentWinW by rememberUpdatedState(winW)
                val currentWinH by rememberUpdatedState(winH)
                val currentOffX by rememberUpdatedState(displayOffX)
                val currentShownOffY by rememberUpdatedState(displayOffY)
                val currentImeBottom by rememberUpdatedState(imeBottomPx)

                AnimatedVisibility(
                    visible = showTouchpadOverlay && !videoSourceIsCamera,
                    enter = fadeIn() + scaleIn(initialScale = 0.92f),
                    exit = fadeOut() + scaleOut(targetScale = 0.92f)
                ) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(displayOffX.roundToInt(), displayOffY.roundToInt()) }
                            .size(with(density) { winW.toDp() }, with(density) { winH.toDp() })
                            .onGloballyPositioned { overlayRectInRoot = it.boundsInRoot() }
                    ) {
                        val touchpadActions = remember(session) {
                            ScrcpyTouchpadActions(
                                onEnsureUhidDevices = { session?.ensureUhidDevices() },
                                onSetMouseButtonState = { mask -> session?.setMouseButtonState(mask) },
                                onMouseMove = { dx, dy -> session?.sendMouseMove(dx, dy) },
                                onMouseClick = { btn -> session?.clickMouseButton(btn) },
                                onMouseScroll = { wheel, pan -> session?.sendMouseScroll(wheel, pan) },
                                onSendKeyStroke = { key -> session?.sendKeyStroke(key) }
                            )
                        }
                        ScrcpyTouchpadOverlay(
                            resetKey = session,
                            actions = touchpadActions,
                            onClose = {
                                if (showTouchpadOverlay) onToggleTouchpadOverlay()
                                overlayRectInRoot = Rect.Zero
                            },
                            isFullScreen = isFullScreen,
                            onDrag = { dx, dy ->
                                val maxOffX = (currentParentW - currentWinW).coerceAtLeast(0f)
                                val maxOffY = (currentParentH - currentWinH).coerceAtLeast(0f)
                                offX = (offX + dx).coerceIn(0f, maxOffX)
                                offY = (offY + dy).coerceIn(0f, maxOffY)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        // Resize grip, bottom-right (enlarged hit area to 36.dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(36.dp)
                                .pointerInput(Unit) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        val maxAllowedW = (currentParentW - currentOffX).coerceAtLeast(minW)
                                        val maxAllowedH = (currentParentH - currentShownOffY - currentImeBottom).coerceAtLeast(minH)
                                        winW = (winW + drag.x).coerceIn(minW, maxAllowedW)
                                        winH = (winH + drag.y).coerceIn(minH, maxAllowedH)
                                    }
                                }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DragHandle,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(16.dp)
                                    .rotate(-45f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ScrcpyAudioOnlyPlayer(
    modifier: Modifier = Modifier,
    config: ScrcpyConfig,
    isRecording: Boolean,
    canRecord: Boolean,
    onToggleRecord: () -> Unit,
    onStop: () -> Unit
) {
    Box(
        modifier = modifier.background(Color(0xFF121212)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(24.dp)
        ) {
            Surface(
                modifier = Modifier.size(64.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                tonalElevation = 4.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.GraphicEq,
                        contentDescription = null,
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.scrcpy_audio_only_banner),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.scrcpy_audio_only_desc),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.7f)
            )
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SuggestionChip(
                    onClick = {},
                    label = { Text(config.audioCodec.uppercase()) }
                )
                SuggestionChip(
                    onClick = {},
                    label = { Text("${config.audioBitRateKbps} Kbps") }
                )
                SuggestionChip(
                    onClick = {},
                    label = {
                        Text(if (config.effectiveAudioSource() == "mic") stringResource(R.string.audio_source_mic) else stringResource(R.string.audio_source_device))
                    }
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (canRecord) {
                IconButton(
                    onClick = onToggleRecord,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isRecording) Color.Red.copy(alpha = 0.8f) else Color.Black.copy(alpha = 0.6f)
                    )
                ) {
                    Icon(
                        if (isRecording) Icons.Filled.Stop else Icons.Filled.FiberManualRecord,
                        contentDescription = stringResource(if (isRecording) R.string.scrcpy_recording_stopped else R.string.scrcpy_recording_started),
                        tint = if (isRecording) Color.White else Color.Red
                    )
                }
            }
            IconButton(
                onClick = onStop,
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cd_stop_mirroring), tint = Color.White)
            }
        }
    }
}
