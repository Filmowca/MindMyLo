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
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.craft.capturespace.App
import com.craft.capturespace.AppLocale
import com.craft.capturespace.R
import com.craft.capturespace.capture.CaptureActivity
import com.craft.capturespace.data.Notifications
import com.craft.capturespace.ui.MainActivity
import com.craft.capturespace.ui.resolveColorScheme
import kotlin.math.abs

/**
 * Samsung Edge Panel–inspired swipe-from-edge overlay powered by SYSTEM_ALERT_WINDOW.
 *
 * - Displays a subtle, translucent capsule handle glued to the right (default) or left screen edge.
 * - Excludes the handle's touch region (144 dp <= Android's 200 dp limit) from Android's system Back
 *   gesture via [View.setSystemGestureExclusionRects].
 * - Opens ONLY on an inward horizontal swipe (threshold 28 dp), never on an accidental tap.
 * - Slides out a vertical Material You quick-action drawer (Voice note, Screenshot, Quick note, Open MindMylo).
 */
class EdgePanelService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private val handler = Handler(Looper.getMainLooper())
    private val settings get() = App.instance.settings
    private val wm: WindowManager get() = getSystemService(WindowManager::class.java)

    private var handleView: EdgeHandleView? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var drawerView: EdgeDrawerOverlay? = null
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
            if (drawerView != null) closeDrawerImmediate()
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
            "edge_side", "edge_pos_pct", "edge_transparency", "theme", "dynamic_colors", "app_language" -> handler.post {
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
        closeDrawerImmediate()
        handleView?.let { v -> runCatching { wm.removeView(v) } }
        handleView = null
        handleParams = null
    }

    // ---------- Expand / Collapse Drawer ----------

    private fun openDrawer() {
        if (drawerView != null || !AndroidSettings.canDrawOverlays(this)) return
        activeAnimator?.cancel()
        handleView?.visibility = View.INVISIBLE

        val overlay = EdgeDrawerOverlay(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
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
            drawerView = overlay
            overlay.animateOpen()
        }.onFailure {
            handleView?.visibility = View.VISIBLE
        }
    }

    private fun closeDrawer(afterClose: (() -> Unit)? = null) {
        val overlay = drawerView
        if (overlay == null) {
            handleView?.visibility = View.VISIBLE
            afterClose?.invoke()
            return
        }
        overlay.animateClose {
            closeDrawerImmediate()
            if (afterClose != null) {
                afterClose.invoke()
            } else {
                handleView?.visibility = View.VISIBLE
            }
        }
    }

    private fun closeDrawerImmediate() {
        activeAnimator?.cancel()
        activeAnimator = null
        drawerView?.let { v -> runCatching { wm.removeView(v) } }
        drawerView = null
    }

    // ---------- Quick Actions ----------

    private fun triggerVoiceCapture() {
        closeDrawer {
            handleView?.visibility = View.VISIBLE
            startActivity(
                Intent(this, CaptureActivity::class.java)
                    .setAction(CaptureActivity.ACTION)
                    .putExtra("mode", "voice")
                    .putExtra(CaptureActivity.EXTRA_HAPTIC, "edge-voice")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun triggerScreenCapture() {
        closeDrawer {
            val ks = KeyService.instance
            if (ks != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Keep edge handle hidden briefly so it never appears inside the captured screenshot.
                handleView?.visibility = View.INVISIBLE
                ks.captureScreen(180L)
                handler.postDelayed({ handleView?.visibility = View.VISIBLE }, 750L)
            } else {
                handleView?.visibility = View.VISIBLE
                startActivity(
                    Intent(this, CaptureActivity::class.java)
                        .setAction(CaptureActivity.ACTION)
                        .putExtra("mode", "screenshot")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    private fun triggerQuickNote() {
        closeDrawer {
            handleView?.visibility = View.VISIBLE
            startActivity(
                Intent(this, CaptureActivity::class.java)
                    .setAction(CaptureActivity.ACTION)
                    .putExtra("mode", "note")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun triggerOpenApp() {
        closeDrawer {
            handleView?.visibility = View.VISIBLE
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    // ---------- 1. Thin Edge Handle View (Swipe-only + System Gesture Exclusion <= 200dp) ----------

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
        private var swiped = false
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
                // Clamp height strictly <= 200dp Android system exclusion limit (HANDLE_HEIGHT_DP = 144dp).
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
            val effectiveAlpha = (if (pressing) (opacityFraction + 0.2f).coerceAtMost(1f) else opacityFraction)

            val baseColor = cs.primary.toArgb()
            val outlineColor = cs.onPrimary.toArgb()

            fillPaint.color = withAlpha(baseColor, (effectiveAlpha * 235f).toInt())
            borderPaint.color = withAlpha(outlineColor, (effectiveAlpha * 130f).toInt())

            val radius = dpF(6f)
            canvas.drawRoundRect(pillRect, radius, radius, fillPaint)
            canvas.drawRoundRect(pillRect, radius, radius, borderPaint)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    swiped = false
                    pressing = true
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swiped) {
                        val inwardDx = if (isRightEdge()) (downRawX - ev.rawX) else (ev.rawX - downRawX)
                        val absDy = abs(ev.rawY - downRawY)
                        if (inwardDx >= dpF(SWIPE_THRESHOLD_DP) && inwardDx >= absDy * 0.75f) {
                            swiped = true
                            pressing = false
                            invalidate()
                            Haptics.shortcut(this@EdgePanelService, "edge-swipe")
                            openDrawer()
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    pressing = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }
    }

    // ---------- 2. Sliding Material You Quick-Action Drawer ----------

    @SuppressLint("ClickableViewAccessibility")
    private inner class EdgeDrawerOverlay(ctx: Context) : FrameLayout(ctx) {
        private val rightEdge = isRightEdge()
        private val cs = resolveColorScheme(ctx, settings.theme, settings.dynamicColors)
        private val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop
        private val cardContainer: LinearLayout
        private val cardWidthPx = dp(96f)
        private val edgeInsetPx = dp(10f)
        private val hiddenOffsetPx: Float
            get() = (cardWidthPx + edgeInsetPx + dp(16f)) * (if (rightEdge) 1f else -1f)

        private var scrimProgress = 0f
        private var startRawX = 0f
        private var startRawY = 0f
        private var draggingBack = false
        private var closing = false

        init {
            isFocusable = true
            isFocusableInTouchMode = true

            val (_, screenH) = screenBounds()
            cardContainer = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                val padH = dp(10f)
                val padV = dp(14f)
                setPadding(padH, padV, padH, padV)
                elevation = dpF(12f)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(26f)
                    setColor(withAlpha(cs.surfaceContainerHigh.toArgb(), 240))
                    setStroke(dp(1f), withAlpha(cs.outlineVariant.toArgb(), 155))
                }
            }

            // Title badge at top of panel
            val header = TextView(ctx).apply {
                text = ctx.getString(R.string.app_name)
                setTextColor(cs.primary.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                paint.isFakeBoldText = true
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            cardContainer.addView(
                header,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10f)
                },
            )

            // 1. Voice note (primary accented action)
            cardContainer.addView(
                buildActionTile(
                    iconKind = ActionIcon.MIC,
                    label = AppLocale.string(ctx, R.string.edge_action_voice),
                    bgColor = cs.primaryContainer.toArgb(),
                    fgColor = cs.onPrimaryContainer.toArgb(),
                    onClick = { Haptics.tap(ctx); triggerVoiceCapture() },
                ),
                tileLayoutParams(bottomDp = 9f),
            )

            // 2. Capture screen / screenshot
            cardContainer.addView(
                buildActionTile(
                    iconKind = ActionIcon.SCREEN,
                    label = AppLocale.string(ctx, R.string.edge_action_screen),
                    bgColor = cs.secondaryContainer.toArgb(),
                    fgColor = cs.onSecondaryContainer.toArgb(),
                    onClick = { Haptics.tap(ctx); triggerScreenCapture() },
                ),
                tileLayoutParams(bottomDp = 9f),
            )

            // 3. Quick text note
            cardContainer.addView(
                buildActionTile(
                    iconKind = ActionIcon.NOTE,
                    label = AppLocale.string(ctx, R.string.edge_action_note),
                    bgColor = cs.secondaryContainer.toArgb(),
                    fgColor = cs.onSecondaryContainer.toArgb(),
                    onClick = { Haptics.tap(ctx); triggerQuickNote() },
                ),
                tileLayoutParams(bottomDp = 10f),
            )

            // Subtle divider
            val divider = View(ctx).apply {
                setBackgroundColor(withAlpha(cs.outlineVariant.toArgb(), 110))
            }
            cardContainer.addView(
                divider,
                LinearLayout.LayoutParams(dp(44f), dp(1f)).apply {
                    bottomMargin = dp(10f)
                },
            )

            // 4. Open MindMylo main screen
            cardContainer.addView(
                buildActionTile(
                    iconKind = ActionIcon.OPEN,
                    label = AppLocale.string(ctx, R.string.edge_action_open),
                    bgColor = cs.surfaceContainerHighest.toArgb(),
                    fgColor = cs.primary.toArgb(),
                    compact = true,
                    onClick = { Haptics.tap(ctx); triggerOpenApp() },
                ),
                tileLayoutParams(bottomDp = 0f),
            )

            val estCardHeight = dp(334f)
            val handleCenterY = (handleParams?.y ?: (screenH / 2)) + dp(HANDLE_HEIGHT_DP * 0.5f)
            val cardTop = (handleCenterY - estCardHeight / 2)
                .coerceIn(dp(48f), (screenH - estCardHeight - dp(48f)).coerceAtLeast(dp(48f)))

            val flp = LayoutParams(cardWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or (if (rightEdge) Gravity.RIGHT else Gravity.LEFT)
                topMargin = cardTop
                if (rightEdge) rightMargin = edgeInsetPx else leftMargin = edgeInsetPx
            }
            cardContainer.translationX = hiddenOffsetPx
            addView(cardContainer, flp)
        }

        private fun tileLayoutParams(bottomDp: Float): LinearLayout.LayoutParams =
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (bottomDp > 0f) bottomMargin = dp(bottomDp)
            }

        private fun buildActionTile(
            iconKind: ActionIcon,
            label: String,
            bgColor: Int,
            fgColor: Int,
            compact: Boolean = false,
            onClick: () -> Unit,
        ): LinearLayout {
            return LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                val vPad = dp(if (compact) 8f else 11f)
                setPadding(dp(6f), vPad, dp(6f), vPad)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(if (compact) 16f else 20f)
                    setColor(bgColor)
                }
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { onClick() }

                val iconSize = dp(if (compact) 20f else 24f)
                addView(
                    EdgeVectorIconView(context, iconKind, fgColor),
                    LinearLayout.LayoutParams(iconSize, iconSize),
                )
                addView(
                    TextView(context).apply {
                        text = label
                        setTextColor(fgColor)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                        paint.isFakeBoldText = true
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(4f)
                    },
                )
            }
        }

        private fun applyProgress(progress: Float) {
            val clamped = progress.coerceIn(0f, 1f)
            scrimProgress = clamped
            cardContainer.translationX = hiddenOffsetPx * (1f - clamped)
            setBackgroundColor(Color.argb((clamped * 72f).toInt(), 0, 0, 0))
        }

        fun animateOpen() {
            requestFocus()
            activeAnimator?.cancel()
            activeAnimator = ValueAnimator.ofFloat(scrimProgress, 1f).apply {
                duration = 210L
                interpolator = DecelerateInterpolator()
                addUpdateListener { applyProgress(it.animatedValue as Float) }
                start()
            }
        }

        fun animateClose(onFinished: () -> Unit) {
            if (closing) return
            closing = true
            activeAnimator?.cancel()
            activeAnimator = ValueAnimator.ofFloat(scrimProgress, 0f).apply {
                duration = 170L
                interpolator = DecelerateInterpolator()
                addUpdateListener { applyProgress(it.animatedValue as Float) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        onFinished()
                    }
                })
                start()
            }
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                closeDrawer()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = ev.rawX
                    startRawY = ev.rawY
                    draggingBack = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val outwardDx = if (rightEdge) (ev.rawX - startRawX) else (startRawX - ev.rawX)
                    val absDy = abs(ev.rawY - startRawY)
                    if (outwardDx > touchSlop && outwardDx > absDy) {
                        draggingBack = true
                        return true
                    }
                }
            }
            return super.onInterceptTouchEvent(ev)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startRawX = ev.rawX
                    startRawY = ev.rawY
                    draggingBack = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val outwardDx = if (rightEdge) (ev.rawX - startRawX) else (startRawX - ev.rawX)
                    if (outwardDx > touchSlop) draggingBack = true
                    if (draggingBack) {
                        val totalDist = abs(hiddenOffsetPx).coerceAtLeast(1f)
                        val progress = 1f - (outwardDx.coerceAtLeast(0f) / totalDist)
                        applyProgress(progress)
                    }
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val outwardDx = if (rightEdge) (ev.rawX - startRawX) else (startRawX - ev.rawX)
                    if (draggingBack) {
                        if (outwardDx >= dpF(24f)) {
                            closeDrawer()
                        } else {
                            animateOpen()
                        }
                        draggingBack = false
                        return true
                    }
                    // Tap outside the panel card dismisses the drawer smoothly
                    if (!isPointInsideCard(ev.x, ev.y)) {
                        closeDrawer()
                    }
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        private fun isPointInsideCard(x: Float, y: Float): Boolean {
            val left = cardContainer.left + cardContainer.translationX
            val right = cardContainer.right + cardContainer.translationX
            val top = cardContainer.top + cardContainer.translationY
            val bottom = cardContainer.bottom + cardContainer.translationY
            return x in left..right && y in top..bottom
        }
    }

    private enum class ActionIcon { MIC, SCREEN, NOTE, OPEN }

    /** Crisp vector icon renderer matching MindMylo's Material 3 iconography. */
    private inner class EdgeVectorIconView(
        ctx: Context,
        private val kind: ActionIcon,
        private val tint: Int,
    ) : View(ctx) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.FILL
        }
        private val rect = RectF()

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            if (w <= 0f) return
            val sw = w * 0.092f
            strokePaint.strokeWidth = sw
            fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
                c.drawLine(x1 * w, y1 * w, x2 * w, y2 * w, strokePaint)

            when (kind) {
                ActionIcon.MIC -> {
                    rect.set(0.36f * w, 0.12f * w, 0.64f * w, 0.58f * w)
                    c.drawRoundRect(rect, 0.14f * w, 0.14f * w, strokePaint)
                    rect.set(0.24f * w, 0.30f * w, 0.76f * w, 0.72f * w)
                    c.drawArc(rect, 0f, 180f, false, strokePaint)
                    ln(0.5f, 0.72f, 0.5f, 0.88f)
                }
                ActionIcon.SCREEN -> {
                    ln(0.16f, 0.33f, 0.16f, 0.16f); ln(0.16f, 0.16f, 0.33f, 0.16f)
                    ln(0.67f, 0.16f, 0.84f, 0.16f); ln(0.84f, 0.16f, 0.84f, 0.33f)
                    ln(0.84f, 0.67f, 0.84f, 0.84f); ln(0.84f, 0.84f, 0.67f, 0.84f)
                    ln(0.33f, 0.84f, 0.16f, 0.84f); ln(0.16f, 0.84f, 0.16f, 0.67f)
                    c.drawCircle(0.5f * w, 0.5f * w, 0.09f * w, fillPaint)
                }
                ActionIcon.NOTE -> {
                    rect.set(0.20f * w, 0.13f * w, 0.80f * w, 0.87f * w)
                    c.drawRoundRect(rect, 0.10f * w, 0.10f * w, strokePaint)
                    ln(0.33f, 0.36f, 0.67f, 0.36f)
                    ln(0.33f, 0.50f, 0.67f, 0.50f)
                    ln(0.33f, 0.64f, 0.55f, 0.64f)
                }
                ActionIcon.OPEN -> {
                    rect.set(0.16f * w, 0.16f * w, 0.84f * w, 0.84f * w)
                    c.drawRoundRect(rect, 0.20f * w, 0.20f * w, strokePaint)
                    ln(0.40f, 0.60f, 0.63f, 0.37f)
                    ln(0.46f, 0.37f, 0.63f, 0.37f)
                    ln(0.63f, 0.37f, 0.63f, 0.54f)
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
        private const val SWIPE_THRESHOLD_DP = 28f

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
