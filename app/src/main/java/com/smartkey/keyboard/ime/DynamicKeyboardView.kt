package com.smartkey.keyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import com.smartkey.keyboard.data.prefs.KeyboardConfig
import com.smartkey.keyboard.data.prefs.ResolvedKeyboardColors
import kotlin.math.abs

class DynamicKeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface OnKeyboardActionListener {
        fun onKeyPress(key: KeySpec)
        fun onLongPressCharacter(text: String)
        fun onMoveCursor(delta: Int)
        fun onKeyDownFeedback(key: KeySpec)
        fun onSwitchKeyboardRequested()
    }

    private data class RenderedKey(
        val spec: KeySpec,
        val rect: RectF,
        val rowIndex: Int,
        val colIndex: Int
    )

    var actionListener: OnKeyboardActionListener? = null

    private var config: KeyboardConfig = KeyboardConfig()
    private var colors: ResolvedKeyboardColors = config.resolveColors()
    private var rows: List<List<KeySpec>> = KeyboardLayoutDefinitions.buildRows(
        KeyboardLayer.LETTERS,
        ShiftState.OFF,
        showNumberRow = true
    )

    private var renderedKeys: List<RenderedKey> = emptyList()
    private var activeKey: RenderedKey? = null
    private var activePointerId: Int = MotionEvent.INVALID_POINTER_ID

    private var downX: Float = 0f
    private var downY: Float = 0f
    private var lastSpaceSlideX: Float = 0f
    private var isSlidingCursor: Boolean = false
    private var longPressTriggered: Boolean = false

    private val handler = Handler(Looper.getMainLooper())
    private var previewPopup: PopupWindow? = null
    private var previewTextView: TextView? = null
    private var variantsPopup: PopupWindow? = null

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }

    private val horizontalPadPx: Float
        get() = dpToPx(5f)
    private val keyGapPx: Float
        get() = dpToPx(5f)
    private val rowGapPx: Float
        get() = dpToPx(7f)
    private val verticalPadPx: Float
        get() = dpToPx(8f)

    private val repeatBackspaceRunnable = object : Runnable {
        override fun run() {
            val current = activeKey ?: return
            if (current.spec.actionType == KeyActionType.BACKSPACE) {
                actionListener?.onKeyPress(current.spec)
                actionListener?.onKeyDownFeedback(current.spec)
                handler.postDelayed(this, 55L)
            }
        }
    }

    private val longPressRunnable = Runnable {
        val current = activeKey ?: return@Runnable
        if (current.spec.actionType == KeyActionType.BACKSPACE) {
            longPressTriggered = true
            handler.post(repeatBackspaceRunnable)
        } else if (current.spec.actionType == KeyActionType.SPACE && !isSlidingCursor) {
            longPressTriggered = true
            actionListener?.onSwitchKeyboardRequested()
        } else if (current.spec.longPressOptions.isNotEmpty()) {
            longPressTriggered = true
            dismissPreviewPopup()
            showVariantsPopup(current)
        }
    }

    fun updateState(
        newConfig: KeyboardConfig,
        layer: KeyboardLayer,
        shiftState: ShiftState,
        enterLabel: String
    ) {
        config = newConfig
        colors = newConfig.resolveColors()
        rows = KeyboardLayoutDefinitions.buildRows(
            layer = layer,
            shiftState = shiftState,
            showNumberRow = newConfig.showNumberRow,
            enterLabel = enterLabel
        )
        setBackgroundColor(colors.backgroundColor)
        applyTypography()
        requestLayout()
        computeKeyRects(width)
        invalidate()
    }

    private fun applyTypography() {
        val typeface: Typeface = config.fontStyle.toTypeface()
        textPaint.typeface = typeface
        textPaint.textSize = spToPx(config.keySize.textSizeSp)
        subTextPaint.typeface = typeface
        subTextPaint.textSize = spToPx(9.5f)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = MeasureSpec.getSize(widthMeasureSpec)
        val rowCount = rows.size.coerceAtLeast(4)
        val rowHeightPx = dpToPx(config.keySize.keyHeightDp.toFloat())
        val totalHeight = (verticalPadPx * 2 +
            rowCount * rowHeightPx +
            (rowCount - 1) * rowGapPx).toInt()
        setMeasuredDimension(desiredWidth, totalHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        computeKeyRects(w)
    }

    private fun computeKeyRects(totalWidth: Int) {
        if (totalWidth <= 0 || rows.isEmpty()) {
            renderedKeys = emptyList()
            return
        }
        val rowHeightPx = dpToPx(config.keySize.keyHeightDp.toFloat())
        val usableWidth = totalWidth - horizontalPadPx * 2f
        val list = ArrayList<RenderedKey>(50)

        var y = verticalPadPx
        rows.forEachIndexed { rowIdx, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
            val totalGaps = (row.size - 1) * keyGapPx
            val availableKeyWidth = (usableWidth - totalGaps).coerceAtLeast(10f)

            // Center shorter rows (like ASDFGHJKL) slightly like standard mobile keyboards
            val isMiddleLetterRow = row.size == 9 && row.first().actionType == KeyActionType.TEXT
            val sideInset = if (isMiddleLetterRow) availableKeyWidth * 0.045f else 0f
            val rowKeyAreaWidth = availableKeyWidth - sideInset * 2f

            var x = horizontalPadPx + sideInset
            row.forEachIndexed { colIdx, key ->
                val keyW = rowKeyAreaWidth * (key.weight / totalWeight)
                val rect = RectF(x, y, x + keyW, y + rowHeightPx)
                list.add(RenderedKey(key, rect, rowIdx, colIdx))
                x += keyW + keyGapPx
            }
            y += rowHeightPx + rowGapPx
        }
        renderedKeys = list
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cornerRadius = dpToPx(config.keyShape.cornerRadiusDp)
        val shadowOffset = dpToPx(1.5f)
        val shadowColor = if (colors.isDark) 0x55000000 else 0x26000000

        for (item in renderedKeys) {
            val isPressed = activeKey == item
            val spec = item.spec
            val rect = item.rect

            // Subtle bottom shadow
            keyShadowPaint.color = shadowColor
            canvas.drawRoundRect(
                rect.left,
                rect.top + shadowOffset,
                rect.right,
                rect.bottom + shadowOffset,
                cornerRadius,
                cornerRadius,
                keyShadowPaint
            )

            keyPaint.color = when {
                spec.isAccent && isPressed -> colors.keyPressedColor
                spec.isAccent -> colors.accentColor
                isPressed -> colors.keyPressedColor
                spec.isSpecial -> colors.specialKeyColor
                else -> colors.keyColor
            }

            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, keyPaint)

            // Main label
            textPaint.color = when {
                spec.isAccent -> colors.accentTextColor
                spec.actionType == KeyActionType.SPACE -> colors.secondaryTextColor
                else -> colors.keyTextColor
            }
            val originalSize = textPaint.textSize
            if (spec.actionType == KeyActionType.SPACE || spec.label.length > 2) {
                textPaint.textSize = spToPx((config.keySize.textSizeSp - 4.5f).coerceAtLeast(11f))
            }

            val fm = textPaint.fontMetrics
            val textY = rect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(spec.label, rect.centerX(), textY, textPaint)
            textPaint.textSize = originalSize

            // Subtle long-press hint (e.g., digit or accent indicator)
            if (spec.longPressOptions.isNotEmpty() && !spec.isSpecial) {
                subTextPaint.color = colors.secondaryTextColor
                canvas.drawText(
                    spec.longPressOptions.first(),
                    rect.right - dpToPx(4f),
                    rect.top + dpToPx(10.5f),
                    subTextPaint
                )
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = event.actionIndex
                activePointerId = event.getPointerId(idx)
                downX = event.getX(idx)
                downY = event.getY(idx)
                lastSpaceSlideX = downX
                isSlidingCursor = false
                longPressTriggered = false

                val hit = findKeyAt(downX, downY)
                activeKey = hit
                if (hit != null) {
                    actionListener?.onKeyDownFeedback(hit.spec)
                    if (config.showKeyPopup && !hit.spec.isSpecial && hit.spec.actionType == KeyActionType.TEXT) {
                        showPreviewPopup(hit)
                    }
                    scheduleLongPress(hit)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val pIdx = event.findPointerIndex(activePointerId)
                if (pIdx < 0) return true
                val curX = event.getX(pIdx)
                val curY = event.getY(pIdx)

                val current = activeKey
                if (current != null && current.spec.actionType == KeyActionType.SPACE) {
                    val deltaTotal = curX - downX
                    if (abs(deltaTotal) > dpToPx(16f)) {
                        isSlidingCursor = true
                        cancelTimers()
                    }
                    if (isSlidingCursor) {
                        val stepPx = dpToPx(14f)
                        val diff = curX - lastSpaceSlideX
                        if (abs(diff) >= stepPx) {
                            val steps = (diff / stepPx).toInt()
                            if (steps != 0) {
                                actionListener?.onMoveCursor(steps)
                                lastSpaceSlideX += steps * stepPx
                            }
                        }
                    }
                    return true
                }

                if (variantsPopup?.isShowing == true) {
                    return true
                }

                val newHit = findKeyAt(curX, curY)
                if (newHit != current && !longPressTriggered) {
                    cancelTimers()
                    activeKey = newHit
                    if (newHit != null && config.showKeyPopup &&
                        !newHit.spec.isSpecial && newHit.spec.actionType == KeyActionType.TEXT
                    ) {
                        showPreviewPopup(newHit)
                    } else {
                        dismissPreviewPopup()
                    }
                    if (newHit != null) scheduleLongPress(newHit)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelTimers()
                dismissPreviewPopup()
                val current = activeKey
                if (current != null && !longPressTriggered && !isSlidingCursor && variantsPopup?.isShowing != true) {
                    actionListener?.onKeyPress(current.spec)
                }
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSlidingCursor = false
                longPressTriggered = false
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                cancelTimers()
                dismissPreviewPopup()
                activeKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                isSlidingCursor = false
                longPressTriggered = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun scheduleLongPress(hit: RenderedKey) {
        val delay = if (hit.spec.actionType == KeyActionType.BACKSPACE) 360L else ViewConfiguration.getLongPressTimeout().toLong()
        if (hit.spec.actionType == KeyActionType.BACKSPACE ||
            hit.spec.actionType == KeyActionType.SPACE ||
            hit.spec.longPressOptions.isNotEmpty()
        ) {
            handler.postDelayed(longPressRunnable, delay)
        }
    }

    private fun cancelTimers() {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(repeatBackspaceRunnable)
    }

    private fun findKeyAt(x: Float, y: Float): RenderedKey? {
        for (item in renderedKeys) {
            if (x >= item.rect.left - keyGapPx / 2f &&
                x <= item.rect.right + keyGapPx / 2f &&
                y >= item.rect.top - rowGapPx / 2f &&
                y <= item.rect.bottom + rowGapPx / 2f
            ) {
                return item
            }
        }
        return null
    }

    private fun showPreviewPopup(hit: RenderedKey) {
        if (windowToken == null) return
        val popupWidth = (hit.rect.width() * 1.35f).toInt().coerceAtLeast(dpToPx(42f).toInt())
        val popupHeight = dpToPx(56f).toInt()

        if (previewPopup == null) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 24f
            }
            previewTextView = tv
            previewPopup = PopupWindow(tv, popupWidth, popupHeight, false).apply {
                isTouchable = false
                isClippingEnabled = false
            }
        }

        val resolved = colors
        val tv = previewTextView ?: return
        tv.text = hit.spec.label
        tv.typeface = config.fontStyle.toTypeface()
        tv.setTextColor(resolved.keyTextColor)
        tv.background = GradientDrawable().apply {
            setColor(resolved.keyPressedColor)
            cornerRadius = dpToPx(config.keyShape.cornerRadiusDp.coerceAtLeast(8f))
            setStroke(dpToPx(1f).toInt(), resolved.accentColor)
        }

        val popup = previewPopup ?: return
        popup.width = popupWidth
        popup.height = popupHeight

        val loc = IntArray(2)
        getLocationInWindow(loc)
        val xOff = (loc[0] + hit.rect.centerX() - popupWidth / 2f).toInt()
        val yOff = (loc[1] + hit.rect.top - popupHeight - dpToPx(4f)).toInt()

        if (popup.isShowing) {
            popup.update(xOff, yOff, popupWidth, popupHeight)
        } else {
            runCatching {
                popup.showAtLocation(this, Gravity.NO_GRAVITY, xOff, yOff)
            }
        }
    }

    private fun dismissPreviewPopup() {
        runCatching {
            if (previewPopup?.isShowing == true) {
                previewPopup?.dismiss()
            }
        }
    }

    private fun showVariantsPopup(hit: RenderedKey) {
        if (windowToken == null || hit.spec.longPressOptions.isEmpty()) return
        dismissVariantsPopup()

        val resolved = colors
        val rowLayout = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(6f).toInt(), dpToPx(6f).toInt(), dpToPx(6f).toInt(), dpToPx(6f).toInt())
            background = GradientDrawable().apply {
                setColor(resolved.toolbarColor)
                cornerRadius = dpToPx(12f)
                setStroke(dpToPx(1.5f).toInt(), resolved.accentColor)
            }
        }

        hit.spec.longPressOptions.forEach { option ->
            val btn = TextView(context).apply {
                text = option
                gravity = Gravity.CENTER
                textSize = 18f
                typeface = config.fontStyle.toTypeface()
                setTextColor(resolved.keyTextColor)
                val size = dpToPx(38f).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = dpToPx(2f).toInt()
                }
                background = GradientDrawable().apply {
                    setColor(resolved.keyColor)
                    cornerRadius = dpToPx(8f)
                }
                setOnClickListener {
                    actionListener?.onLongPressCharacter(option)
                    dismissVariantsPopup()
                }
            }
            rowLayout.addView(btn)
        }

        rowLayout.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val popup = PopupWindow(
            rowLayout,
            rowLayout.measuredWidth,
            rowLayout.measuredHeight,
            true
        ).apply {
            isOutsideTouchable = true
        }
        variantsPopup = popup

        val loc = IntArray(2)
        getLocationInWindow(loc)
        val xOff = (loc[0] + hit.rect.centerX() - rowLayout.measuredWidth / 2f)
            .toInt()
            .coerceIn(dpToPx(4f).toInt(), (width - rowLayout.measuredWidth - dpToPx(4f)).toInt().coerceAtLeast(0))
        val yOff = (loc[1] + hit.rect.top - rowLayout.measuredHeight - dpToPx(6f)).toInt()

        runCatching {
            popup.showAtLocation(this, Gravity.NO_GRAVITY, xOff, yOff)
        }
    }

    private fun dismissVariantsPopup() {
        runCatching {
            if (variantsPopup?.isShowing == true) {
                variantsPopup?.dismiss()
            }
        }
        variantsPopup = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        cancelTimers()
        dismissPreviewPopup()
        dismissVariantsPopup()
    }

    private fun dpToPx(dp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics)

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, resources.displayMetrics)
}
