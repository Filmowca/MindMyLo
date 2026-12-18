package com.craft.capturespace.shortcuts

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.compose.ui.graphics.toArgb
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.capture.CaptureActivity
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.ui.resolveColorScheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Radial / Pie Edge Menu overlay service (SYSTEM_ALERT_WINDOW).
 *
 * - Thin translucent handle glued to the right (default) or left screen edge, with
 *   [View.setSystemGestureExclusionRects] (144 dp <= 200 dp Android limit) so it never collides
 *   with Android's system Back gesture.
 * - Operated in ONE continuous motion (Swipe & Release, zero clicking):
 *   touch handle -> slide inward onto a pie sector (visual highlight + subtle haptic tick) ->
 *   lift finger to immediately trigger that sector's assigned action ("voice", "screen", "note", "camera").
 *   Lifting finger back on the screen edge, inside the inner hub, or far outside cancels cleanly.
 */
class EdgePanelService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val handler = Handler(Looper.getMainLooper())
    private val settings get() = App.instance.settings
    private val wm: WindowManager get() = getSystemService(WindowManager::class.java)

    private var handleView: EdgeHandleView? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var pieView: RadialPieOverlayView? = null
    private var activeAnimator: ValueAnimator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        promoteToForeground()
        settings.prefs.registerOnSharedPreferenceChangeListener(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        promoteToForeground()
        if (!settings.edgePanel || !AndroidSettings.canDrawOverlays(this)) {
            removeAllOverlays()
            stopSelf()
            return START_NOT_STICKY
        }
        ensureHandle()
        return START_STICKY
    }

    override fun onDestroy() {
        settings.prefs.unregisterOnSharedPreferenceChangeListener(this)
        activeAnimator?.cancel()
        removeAllOverlays()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.post {
            closePieImmediate()
            updateHandleLayoutAndAppearance()
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            "edge_panel" -> handler.post {
                if (!settings.edgePanel || !AndroidSettings.canDrawOverlays(this)) {
                    removeAllOverlays()
                    stopSelf()
                } else {
                    ensureHandle()
                }
            }
            "edge_side", "edge_pos_pct", "edge_transparency", "edge_pie_actions", "edge_pie_order",
            "theme", "dynamic_colors", "app_language" -> handler.post {
                updateHandleLayoutAndAppearance()
            }
        }
    }

    private fun promoteToForeground() {
        runCatching {
            Notifications.createChannels(this)
            val notif = Notifications.edgePanelNotification(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(Notifications.ID_EDGE, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(Notifications.ID_EDGE, notif)
            }
        }
    }

    private fun isRightEdge(): Boolean = settings.edgeSide != "left"

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
    private fun dpF(value: Float): Float = value * resources.displayMetrics.density

    private fun screenBounds(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width() to b.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun computeHandleY(screenH: Int, handleH: Int): Int {
        val margin = dp(52f)
        val minY = margin
        val maxY = (screenH - handleH - margin).coerceAtLeast(minY)
        val fraction = (settings.edgePositionPercent.coerceIn(10, 90) - 10) / 80f
        return (minY + fraction * (maxY - minY)).toInt()
    }

    private fun ensureHandle() {
        if (!AndroidSettings.canDrawOverlays(this)) return
        if (handleView != null) {
            updateHandleLayoutAndAppearance()
            return
        }
        val (_, screenH) = screenBounds()
        val touchW = dp(HANDLE_TOUCH_WIDTH_DP)
        val touchH = dp(HANDLE_HEIGHT_DP)
        val lp = WindowManager.LayoutParams(
            touchW,
            touchH,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or (if (isRightEdge()) Gravity.RIGHT else Gravity.LEFT)
            x = 0
            y = computeHandleY(screenH, touchH)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        val view = EdgeHandleView(this)
        runCatching {
            wm.addView(view, lp)
            handleView = view
            handleParams = lp
        }
    }

    private fun updateHandleLayoutAndAppearance() {
        val view = handleView ?: return
        val lp = handleParams ?: return
        val (_, screenH) = screenBounds()
        val touchH = dp(HANDLE_HEIGHT_DP)
        lp.gravity = Gravity.TOP or (if (isRightEdge()) Gravity.RIGHT else Gravity.LEFT)
        lp.x = 0
        lp.y = computeHandleY(screenH, touchH)
        runCatching { wm.updateViewLayout(view, lp) }
        view.invalidate()
    }

    private fun removeAllOverlays() {
        closePieImmediate()
        handleView?.let { v -> runCatching { wm.removeView(v) } }
        handleView = null
        handleParams = null
    }

    // ---------- Show / Update / Dismiss Radial Pie Menu ----------

    private fun showPieAt(rawAnchorY: Float) {
        if (pieView != null || !AndroidSettings.canDrawOverlays(this)) return
        activeAnimator?.cancel()
        val actions = settings.enabledEdgeActions()
        val overlay = RadialPieOverlayView(this, actions, rawAnchorY)
        // Non-touchable & non-focusable so the ongoing single-finger gesture on EdgeHandleView
        // continues receiving every ACTION_MOVE and ACTION_UP seamlessly without breaking pointer stream!
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        runCatching {
            wm.addView(overlay, lp)
            pieView = overlay
            handleView?.alpha = 0f
            overlay.animateOpen()
        }
    }

    private fun dismissPieAndRun(actionId: String?) {
        val overlay = pieView
        if (overlay == null) {
            handleView?.alpha = 1f
            if (actionId != null) executeAction(actionId)
            return
        }
        overlay.animateClose {
            closePieImmediate()
            if (actionId != null) {
                executeAction(actionId)
            } else {
                handleView?.alpha = 1f
            }
        }
    }

    private fun closePieImmediate() {
        activeAnimator?.cancel()
        activeAnimator = null
        pieView?.let { v -> runCatching { wm.removeView(v) } }
        pieView = null
        handleView?.alpha = 1f
    }

    // ---------- Execute Selected Sector Action ----------

    private fun executeAction(actionId: String) {
        when (actionId) {
            "voice" -> {
                handleView?.alpha = 1f
                Haptics.shortcut(this, "pie-voice")
                startActivity(
                    Intent(this, CaptureActivity::class.java)
                        .setAction(CaptureActivity.ACTION)
                        .putExtra("mode", "voice")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            "screen" -> {
                Haptics.shortcut(this, "pie-screen")
                val ks = KeyService.instance
                if (ks != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    handleView?.visibility = View.INVISIBLE
                    handleView?.alpha = 1f
                    ks.captureScreen(180L)
                    handler.postDelayed({ handleView?.visibility = View.VISIBLE }, 780L)
                } else {
                    handleView?.alpha = 1f
                    startActivity(
                        Intent(this, CaptureActivity::class.java)
                            .setAction(CaptureActivity.ACTION)
                            .putExtra("mode", "screenshot")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
            "note" -> {
                handleView?.alpha = 1f
                Haptics.shortcut(this, "pie-note")
                startActivity(
                    Intent(this, CaptureActivity::class.java)
                        .setAction(CaptureActivity.ACTION)
                        .putExtra("mode", "note")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            "camera" -> {
                handleView?.alpha = 1f
                Haptics.shortcut(this, "pie-camera")
                startActivity(
                    Intent(this, CaptureActivity::class.java)
                        .setAction(CaptureActivity.ACTION)
                        .putExtra("mode", "photo")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            else -> handleView?.alpha = 1f
        }
    }

    // ---------- 1. Edge Handle View (Continuous Swipe-and-Release + System Gesture Exclusion <= 200dp) ----------

    @SuppressLint("ClickableViewAccessibility")
    private inner class EdgeHandleView(ctx: Context) : View(ctx) {
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1f)
        }
        private val pillRect = RectF()
        private val exclusionRect = Rect()

        private var downRawX = 0f
        private var downRawY = 0f
        private var pieOpened = false
        private var pressing = false

        init {
            contentDescription = AppLocale.string(ctx, R.string.settings_edge_section)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            applyGestureExclusion(right - left, bottom - top)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            applyGestureExclusion(w, h)
        }

        private fun applyGestureExclusion(w: Int, h: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && w > 0 && h > 0) {
                val clampedH = h.coerceAtMost(dp(196f))
                exclusionRect.set(0, 0, w, clampedH)
                systemGestureExclusionRects = listOf(exclusionRect)
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cs = resolveColorScheme(context, settings.theme, settings.dynamicColors)
            val rightEdge = isRightEdge()
            val w = width.toFloat()
            val h = height.toFloat()

            val pillW = dpF(if (pressing) 6.5f else 4.5f)
            val pillH = dpF(HANDLE_PILL_HEIGHT_DP).coerceAtMost(h - dpF(8f))
            val top = (h - pillH) * 0.5f
            val bottom = top + pillH

            if (rightEdge) {
                pillRect.set(w - pillW, top, w + pillW * 0.45f, bottom)
            } else {
                pillRect.set(-pillW * 0.45f, top, pillW, bottom)
            }

            val opacityFraction = ((100 - settings.edgeTransparency.coerceIn(0, 80)).coerceIn(20, 100)) / 100f
            val effectiveAlpha = if (pressing) (opacityFraction + 0.2f).coerceAtMost(1f) else opacityFraction

            fillPaint.color = withAlpha(cs.primary.toArgb(), (effectiveAlpha * 235f).toInt())
            borderPaint.color = withAlpha(cs.onPrimary.toArgb(), (effectiveAlpha * 130f).toInt())

            val radius = dpF(6f)
            canvas.drawRoundRect(pillRect, radius, radius, fillPaint)
            canvas.drawRoundRect(pillRect, radius, radius, borderPaint)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    pieOpened = false
                    pressing = true
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val inwardDx = if (isRightEdge()) (downRawX - ev.rawX) else (ev.rawX - downRawX)
                    val absDy = abs(ev.rawY - downRawY)
                    if (!pieOpened && inwardDx >= dpF(SWIPE_OPEN_THRESHOLD_DP) && inwardDx >= absDy * 0.7f) {
                        pieOpened = true
                        Haptics.shortcut(this@EdgePanelService, "edge-pie-open")
                        showPieAt(downRawY)
                    }
                    if (pieOpened) {
                        pieView?.updatePointer(ev.rawX, ev.rawY)
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    pressing = false
                    invalidate()
                    if (pieOpened) {
                        pieView?.updatePointer(ev.rawX, ev.rawY)
                        val chosen = pieView?.selectedActionId()
                        pieOpened = false
                        dismissPieAndRun(chosen)
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pressing = false
                    pieOpened = false
                    invalidate()
                    dismissPieAndRun(null)
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }
    }

    // ---------- 2. Material You Radial / Semicircular Pie Menu View ----------

    private inner class RadialPieOverlayView(
        ctx: Context,
        private val actions: List<String>,
        rawTouchY: Float,
    ) : View(ctx) {
        private val rightEdge = isRightEdge()
        private val cs = resolveColorScheme(ctx, settings.theme, settings.dynamicColors)
        private val screenSize = screenBounds()
        private val innerRadius = dpF(44f)
        private val outerRadius = dpF(146f)
        private val expandedOuterRadius = dpF(160f)
        private val maxCaptureRadius = dpF(230f)

        private val centerX: Float = if (rightEdge) screenSize.first.toFloat() else 0f
        private val centerY: Float = rawTouchY.coerceIn(
            expandedOuterRadius + dpF(56f),
            (screenSize.second - expandedOuterRadius - dpF(44f)).coerceAtLeast(expandedOuterRadius + dpF(56f)),
        )

        private val wedgePath = Path()
        private val outerRect = RectF()
        private val innerRect = RectF()
        private val iconRect = RectF()
        private val pillRect = RectF()

        private val wedgeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val wedgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dpF(1.3f)
        }
        private val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = dpF(11f)
            isFakeBoldText = true
        }
        private val tooltipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = dpF(13f)
            isFakeBoldText = true
        }

        private var openProgress = 0f
        private var hoveredIndex = -1
        private var closing = false

        fun selectedActionId(): String? = actions.getOrNull(hoveredIndex)

        fun updatePointer(rawX: Float, rawY: Float) {
            val dxInward = if (rightEdge) (centerX - rawX) else (rawX - centerX)
            val dy = rawY - centerY
            val dist = hypot(dxInward.coerceAtLeast(0f), dy)

            val nextHover = if (actions.isEmpty() || dxInward < dpF(18f) || dist < innerRadius || dist > maxCaptureRadius) {
                -1
            } else {
                // Angle from -90 deg (top) to +90 deg (bottom)
                val angleDeg = (atan2(dy.toDouble(), dxInward.coerceAtLeast(0.001f).toDouble()) * 180.0 / PI).toFloat()
                val normalized = ((angleDeg + 90f) / 180f).coerceIn(0f, 0.9999f)
                (normalized * actions.size).toInt().coerceIn(0, actions.lastIndex)
            }

            if (nextHover != hoveredIndex) {
                hoveredIndex = nextHover
                if (nextHover >= 0) Haptics.tap(context)
                invalidate()
            }
        }

        fun animateOpen() {
            activeAnimator?.cancel()
            activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 165L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    openProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        fun animateClose(onEnd: () -> Unit) {
            if (closing) return
            closing = true
            activeAnimator?.cancel()
            activeAnimator = ValueAnimator.ofFloat(openProgress, 0f).apply {
                duration = 120L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    openProgress = it.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        onEnd()
                    }
                })
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val p = openProgress.coerceIn(0f, 1f)
            if (p <= 0.01f) return

            // Soft backdrop dim
            canvas.drawColor(Color.argb((p * 76f).toInt(), 0, 0, 0))

            val count = actions.size.coerceAtLeast(1)
            val sectorSpan = 180f / count
            val gapDeg = if (count > 1) 2.6f else 0f

            val surfColor = cs.surfaceContainerHigh.toArgb()
            val borderColor = cs.outlineVariant.toArgb()
            val primaryColor = cs.primary.toArgb()
            val onPrimaryColor = cs.onPrimary.toArgb()
            val onSurfColor = cs.onSurface.toArgb()

            for (i in actions.indices) {
                val selected = i == hoveredIndex
                val rIn = innerRadius * (0.65f + 0.35f * p)
                val rOut = (if (selected) expandedOuterRadius else outerRadius) * (0.55f + 0.45f * p)

                // Convert local top-to-bottom sector [i * sectorSpan .. (i+1) * sectorSpan] into Canvas sweep angles:
                // Canvas 0 deg = +X (right), 90 deg = +Y (down), 180 deg = -X (left), 270 deg = -Y (up).
                val localStart = -90f + i * sectorSpan + gapDeg * 0.5f
                val localSweep = (sectorSpan - gapDeg).coerceAtLeast(8f)

                val canvasStartDeg: Float
                val canvasSweepDeg: Float
                if (rightEdge) {
                    // Facing left: local -90 (up) -> 270 deg; local 0 (left) -> 180 deg; local +90 (down) -> 90 deg
                    canvasStartDeg = 180f - localStart
                    canvasSweepDeg = -localSweep
                } else {
                    // Facing right: local -90 (up) -> -90 deg; local 0 (right) -> 0 deg; local +90 (down) -> +90 deg
                    canvasStartDeg = localStart
                    canvasSweepDeg = localSweep
                }

                outerRect.set(centerX - rOut, centerY - rOut, centerX + rOut, centerY + rOut)
                innerRect.set(centerX - rIn, centerY - rIn, centerX + rIn, centerY + rIn)

                wedgePath.reset()
                wedgePath.arcTo(outerRect, canvasStartDeg, canvasSweepDeg, true)
                wedgePath.arcTo(innerRect, canvasStartDeg + canvasSweepDeg, -canvasSweepDeg, false)
                wedgePath.close()

                wedgeFillPaint.color = withAlpha(
                    if (selected) primaryColor else surfColor,
                    ((if (selected) 248f else 236f) * p).toInt(),
                )
                wedgeBorderPaint.color = withAlpha(
                    if (selected) onPrimaryColor else borderColor,
                    ((if (selected) 190f else 155f) * p).toInt(),
                )
                canvas.drawPath(wedgePath, wedgeFillPaint)
                canvas.drawPath(wedgePath, wedgeBorderPaint)

                // Draw sector icon + short label at sector centroid
                val midDeg = canvasStartDeg + canvasSweepDeg * 0.5f
                val midRad = midDeg * (PI / 180.0)
                val midR = (rIn + rOut) * 0.52f
                val cx = centerX + (cos(midRad) * midR).toFloat()
                val cy = centerY + (sin(midRad) * midR).toFloat()

                val fg = withAlpha(if (selected) onPrimaryColor else onSurfColor, (255f * p).toInt())
                drawActionIcon(canvas, actions[i], cx, cy - dpF(7f), dpF(if (selected) 23f else 20f), fg)

                labelPaint.color = fg
                val shortLabel = actionShortLabel(context, actions[i])
                canvas.drawText(shortLabel, cx, cy + dpF(14f), labelPaint)
            }

            // Inner cancel hub semicircle
            val hubR = (innerRadius - dpF(4f)) * p
            outerRect.set(centerX - hubR, centerY - hubR, centerX + hubR, centerY + hubR)
            hubPaint.color = withAlpha(cs.surfaceContainerHighest.toArgb(), (225f * p).toInt())
            canvas.drawArc(outerRect, if (rightEdge) 90f else -90f, 180f, true, hubPaint)

            // Draw subtle X in inner cancel hub
            val hubIconX = centerX + (if (rightEdge) -hubR * 0.48f else hubR * 0.48f)
            val xHalf = dpF(5f) * p
            iconStrokePaint.color = withAlpha(cs.onSurfaceVariant.toArgb(), (190f * p).toInt())
            iconStrokePaint.strokeWidth = dpF(1.8f)
            canvas.drawLine(hubIconX - xHalf, centerY - xHalf, hubIconX + xHalf, centerY + xHalf, iconStrokePaint)
            canvas.drawLine(hubIconX + xHalf, centerY - xHalf, hubIconX - xHalf, centerY + xHalf, iconStrokePaint)

            // Floating active-action pill tooltip above the pie when hovering a sector
            val activeAction = actions.getOrNull(hoveredIndex)
            if (activeAction != null) {
                val fullText = actionFullLabel(context, activeAction)
                val padH = dpF(16f)
                val pillH = dpF(34f)
                val pillW = (tooltipTextPaint.measureText(fullText) + padH * 2f).coerceAtLeast(dpF(96f))
                val pillCenterX = if (rightEdge) {
                    (centerX - expandedOuterRadius * 0.65f).coerceAtMost(screenSize.first - pillW * 0.5f - dpF(12f))
                } else {
                    (centerX + expandedOuterRadius * 0.65f).coerceAtLeast(pillW * 0.5f + dpF(12f))
                }
                val pillTop = (centerY - expandedOuterRadius - pillH - dpF(14f)).coerceAtLeast(dpF(36f))
                pillRect.set(pillCenterX - pillW * 0.5f, pillTop, pillCenterX + pillW * 0.5f, pillTop + pillH)

                wedgeFillPaint.color = withAlpha(cs.primaryContainer.toArgb(), (248f * p).toInt())
                wedgeBorderPaint.color = withAlpha(cs.primary.toArgb(), (180f * p).toInt())
                canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, wedgeFillPaint)
                canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, wedgeBorderPaint)

                tooltipTextPaint.color = withAlpha(cs.onPrimaryContainer.toArgb(), (255f * p).toInt())
                val textY = pillRect.centerY() - (tooltipTextPaint.descent() + tooltipTextPaint.ascent()) * 0.5f
                canvas.drawText(fullText, pillRect.centerX(), textY, tooltipTextPaint)
            }
        }

        private fun drawActionIcon(c: Canvas, actionId: String, cx: Float, cy: Float, size: Float, color: Int) {
            val left = cx - size * 0.5f
            val top = cy - size * 0.5f
            val sw = size * 0.095f
            iconStrokePaint.color = color
            iconStrokePaint.strokeWidth = sw
            iconFillPaint.color = color

            fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
                c.drawLine(left + x1 * size, top + y1 * size, left + x2 * size, top + y2 * size, iconStrokePaint)

            when (actionId) {
                "voice" -> {
                    iconRect.set(left + 0.36f * size, top + 0.12f * size, left + 0.64f * size, top + 0.58f * size)
                    c.drawRoundRect(iconRect, 0.14f * size, 0.14f * size, iconStrokePaint)
                    iconRect.set(left + 0.24f * size, top + 0.30f * size, left + 0.76f * size, top + 0.72f * size)
                    c.drawArc(iconRect, 0f, 180f, false, iconStrokePaint)
                    ln(0.50f, 0.72f, 0.50f, 0.88f)
                }
                "screen" -> {
                    ln(0.16f, 0.33f, 0.16f, 0.16f); ln(0.16f, 0.16f, 0.33f, 0.16f)
                    ln(0.67f, 0.16f, 0.84f, 0.16f); ln(0.84f, 0.16f, 0.84f, 0.33f)
                    ln(0.84f, 0.67f, 0.84f, 0.84f); ln(0.84f, 0.84f, 0.67f, 0.84f)
                    ln(0.33f, 0.84f, 0.16f, 0.84f); ln(0.16f, 0.84f, 0.16f, 0.67f)
                    c.drawCircle(left + 0.50f * size, top + 0.50f * size, 0.09f * size, iconFillPaint)
                }
                "note" -> {
                    iconRect.set(left + 0.20f * size, top + 0.13f * size, left + 0.80f * size, top + 0.87f * size)
                    c.drawRoundRect(iconRect, 0.10f * size, 0.10f * size, iconStrokePaint)
                    ln(0.33f, 0.36f, 0.67f, 0.36f)
                    ln(0.33f, 0.50f, 0.67f, 0.50f)
                    ln(0.33f, 0.64f, 0.55f, 0.64f)
                }
                "camera" -> {
                    iconRect.set(left + 0.12f * size, top + 0.28f * size, left + 0.88f * size, top + 0.82f * size)
                    c.drawRoundRect(iconRect, 0.10f * size, 0.10f * size, iconStrokePaint)
                    c.drawCircle(left + 0.50f * size, top + 0.55f * size, 0.14f * size, iconStrokePaint)
                    ln(0.36f, 0.28f, 0.42f, 0.18f)
                    ln(0.42f, 0.18f, 0.58f, 0.18f)
                    ln(0.58f, 0.18f, 0.64f, 0.28f)
                }
            }
        }
    }

    private fun withAlpha(argb: Int, alpha255: Int): Int =
        Color.argb(alpha255.coerceIn(0, 255), Color.red(argb), Color.green(argb), Color.blue(argb))

    companion object {
        private const val HANDLE_TOUCH_WIDTH_DP = 22f
        private const val HANDLE_HEIGHT_DP = 144f
        private const val HANDLE_PILL_HEIGHT_DP = 112f
        private const val SWIPE_OPEN_THRESHOLD_DP = 20f

        fun actionShortLabel(ctx: Context, actionId: String): String = when (actionId) {
            "voice" -> AppLocale.string(ctx, R.string.edge_action_voice)
            "screen" -> AppLocale.string(ctx, R.string.edge_action_screen)
            "note" -> AppLocale.string(ctx, R.string.edge_action_note)
            "camera" -> AppLocale.string(ctx, R.string.edge_action_camera)
            else -> AppLocale.string(ctx, R.string.edge_action_open)
        }

        fun actionFullLabel(ctx: Context, actionId: String): String = when (actionId) {
            "voice" -> AppLocale.string(ctx, R.string.shortcut_voice)
            "screen" -> AppLocale.string(ctx, R.string.shortcut_screen)
            "note" -> AppLocale.string(ctx, R.string.shortcut_note)
            "camera" -> AppLocale.string(ctx, R.string.shortcut_photo)
            else -> ctx.getString(R.string.app_name)
        }

        fun sync(ctx: Context) {
            val appCtx = ctx.applicationContext
            if (!App.isReady()) return
            val s = App.instance.settings
            if (s.edgePanel && AndroidSettings.canDrawOverlays(appCtx)) {
                val intent = Intent(appCtx, EdgePanelService::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        appCtx.startForegroundService(intent)
                    } else {
                        appCtx.startService(intent)
                    }
                } catch (_: Exception) {
                    runCatching { appCtx.startService(intent) }
                }
            } else {
                runCatching { appCtx.stopService(Intent(appCtx, EdgePanelService::class.java)) }
            }
        }
    }
}
