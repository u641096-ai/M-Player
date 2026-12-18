package com.example.textreader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewParent
import android.widget.ScrollView
import androidx.appcompat.widget.AppCompatTextView
import kotlin.math.hypot

class LyricsTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.textViewStyle
) : AppCompatTextView(context, attrs, defStyleAttr) {

    enum class DragTarget { NONE, START, END }

    private var selStart = -1
    private var selEnd = -1
    private var anchorOffset = -1
    private var isDraggingSelection = false
    private var dragTarget = DragTarget.NONE

    private var downX = 0f
    private var downY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var movedTooFar = false

    private var startHandleX = -1f
    private var startHandleY = -1f
    private var endHandleX = -1f
    private var endHandleY = -1f

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val handleRadiusPx = dpToPx(28f)
    private val bracketArmPx = dpToPx(5f)
    private val autoScrollEdgePx = dpToPx(44f)
    private val autoScrollStepPx = dpToPx(7f).toInt().coerceAtLeast(4)

    private var autoScrollDir = 0
    private val tvLocation = IntArray(2)
    private val svLocation = IntArray(2)

    private val bracketPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = dpToPx(2f)
    }

    var onSelectionChanged: ((Boolean) -> Unit)? = null

    private val longPressRunnable = Runnable {
        val cs = text
        val len = cs?.length ?: 0
        if (len <= 0 || cs == null) return@Runnable

        var off = getSafeOffset(downX, downY).coerceIn(0, len - 1)
        if (cs[off] == '\n' && off > 0 && cs[off - 1] != '\n') {
            off -= 1
        }
        anchorOffset = off
        selStart = off
        selEnd = (off + 1).coerceAtMost(len)
        isDraggingSelection = true
        parent?.requestDisallowInterceptTouchEvent(true)
        invalidate()
        onSelectionChanged?.invoke(hasBracketSelection())
    }

    private val autoScrollRunnable = object : Runnable {
        override fun run() {
            if (autoScrollDir == 0 || (!isDraggingSelection && dragTarget == DragTarget.NONE)) {
                return
            }
            val sv = findParentScrollView() ?: return
            val prevScrollY = sv.scrollY
            sv.scrollBy(0, autoScrollDir * autoScrollStepPx)
            if (sv.scrollY != prevScrollY) {
                getLocationOnScreen(tvLocation)
                val localX = lastRawX - tvLocation[0]
                val localY = lastRawY - tvLocation[1]
                updateDragByLocalPos(localX, localY)
            }
            postDelayed(this, 16L)
        }
    }

    init {
        setTextIsSelectable(false)
        highlightColor = Color.TRANSPARENT
    }

    fun hasBracketSelection(): Boolean {
        val len = text?.length ?: 0
        return selStart in 0 until len && selEnd in (selStart + 1)..len
    }

    fun getSelectedText(): String {
        if (!hasBracketSelection()) return ""
        return text.subSequence(selStart, selEnd).toString()
    }

    fun clearSelection() {
        removeCallbacks(longPressRunnable)
        stopAutoScroll()
        selStart = -1
        selEnd = -1
        anchorOffset = -1
        isDraggingSelection = false
        dragTarget = DragTarget.NONE
        startHandleX = -1f
        startHandleY = -1f
        endHandleX = -1f
        endHandleY = -1f
        invalidate()
        onSelectionChanged?.invoke(false)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        stopAutoScroll()
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val len = text?.length ?: 0
        if (len <= 0) return super.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastRawX = event.rawX
                lastRawY = event.rawY
                movedTooFar = false
                isDraggingSelection = false
                dragTarget = DragTarget.NONE
                stopAutoScroll()

                if (hasBracketSelection()) {
                    val distStart = if (startHandleX >= 0f) hypot(downX - startHandleX, downY - startHandleY) else Float.MAX_VALUE
                    val distEnd = if (endHandleX >= 0f) hypot(downX - endHandleX, downY - endHandleY) else Float.MAX_VALUE
                    if (distStart <= handleRadiusPx || distEnd <= handleRadiusPx) {
                        dragTarget = if (distStart <= distEnd) DragTarget.START else DragTarget.END
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true
                    }
                }

                postDelayed(longPressRunnable, longPressTimeout)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                lastRawX = event.rawX
                lastRawY = event.rawY

                if (isDraggingSelection || dragTarget != DragTarget.NONE) {
                    updateDragByLocalPos(event.x, event.y)
                    updateAutoScroll(event.rawY)
                    return true
                }

                if (!movedTooFar && hypot(event.x - downX, event.y - downY) > touchSlop) {
                    movedTooFar = true
                    removeCallbacks(longPressRunnable)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                stopAutoScroll()
                parent?.requestDisallowInterceptTouchEvent(false)

                if (isDraggingSelection || dragTarget != DragTarget.NONE) {
                    isDraggingSelection = false
                    dragTarget = DragTarget.NONE
                    onSelectionChanged?.invoke(hasBracketSelection())
                    return true
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                stopAutoScroll()
                parent?.requestDisallowInterceptTouchEvent(false)
                isDraggingSelection = false
                dragTarget = DragTarget.NONE
                return false
            }
        }
        return super.onTouchEvent(event)
    }

    private fun updateDragByLocalPos(x: Float, y: Float) {
        val len = text?.length ?: 0
        if (len <= 0) return

        if (dragTarget == DragTarget.START) {
            val off = getSafeOffset(x, y).coerceIn(0, selEnd - 1)
            if (off != selStart) {
                selStart = off
                invalidate()
            }
        } else if (dragTarget == DragTarget.END) {
            val off = getSafeOffset(x, y).coerceIn(selStart + 1, len)
            if (off != selEnd) {
                selEnd = off
                invalidate()
            }
        } else if (isDraggingSelection) {
            val off = getSafeOffset(x, y).coerceIn(0, len)
            if (off >= anchorOffset) {
                selStart = anchorOffset
                selEnd = maxOf(off, anchorOffset + 1).coerceAtMost(len)
            } else {
                selStart = off
                selEnd = (anchorOffset + 1).coerceAtMost(len)
            }
            invalidate()
        }
    }

    private fun updateAutoScroll(rawY: Float) {
        val sv = findParentScrollView()
        if (sv == null) {
            stopAutoScroll()
            return
        }
        sv.getLocationOnScreen(svLocation)
        val top = svLocation[1].toFloat()
        val bottom = top + sv.height
        val newDir = when {
            rawY < top + autoScrollEdgePx -> -1
            rawY > bottom - autoScrollEdgePx -> 1
            else -> 0
        }
        if (newDir != autoScrollDir) {
            autoScrollDir = newDir
            removeCallbacks(autoScrollRunnable)
            if (autoScrollDir != 0) {
                post(autoScrollRunnable)
            }
        }
    }

    private fun stopAutoScroll() {
        autoScrollDir = 0
        removeCallbacks(autoScrollRunnable)
    }

    private fun findParentScrollView(): ScrollView? {
        var p: ViewParent? = parent
        while (p != null) {
            if (p is ScrollView) return p
            p = p.parent
        }
        return null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!hasBracketSelection()) return
        val tvLayout = layout ?: return

        val fm = paint.fontMetrics

        // 시작 '[' 그리기
        val startLine = tvLayout.getLineForOffset(selStart)
        val startX = tvLayout.getPrimaryHorizontal(selStart) + totalPaddingLeft
        val startBase = tvLayout.getLineBaseline(startLine) + totalPaddingTop.toFloat()
        val startTop = startBase + fm.ascent
        val startBottom = startBase + fm.descent

        canvas.drawLine(startX, startTop, startX, startBottom, bracketPaint)
        canvas.drawLine(startX, startTop, startX + bracketArmPx, startTop, bracketPaint)
        canvas.drawLine(startX, startBottom, startX + bracketArmPx, startBottom, bracketPaint)
        startHandleX = startX
        startHandleY = (startTop + startBottom) / 2f

        // 끝 ']' 그리기
        val endLine = tvLayout.getLineForOffset((selEnd - 1).coerceAtLeast(0))
        val endX = if (selEnd >= tvLayout.getLineEnd(endLine)) {
            tvLayout.getLineRight(endLine) + totalPaddingLeft
        } else {
            tvLayout.getPrimaryHorizontal(selEnd) + totalPaddingLeft
        }
        val endBase = tvLayout.getLineBaseline(endLine) + totalPaddingTop.toFloat()
        val endTop = endBase + fm.ascent
        val endBottom = endBase + fm.descent

        canvas.drawLine(endX, endTop, endX, endBottom, bracketPaint)
        canvas.drawLine(endX - bracketArmPx, endTop, endX, endTop, bracketPaint)
        canvas.drawLine(endX - bracketArmPx, endBottom, endX, endBottom, bracketPaint)
        endHandleX = endX
        endHandleY = (endTop + endBottom) / 2f
    }

    private fun getSafeOffset(x: Float, y: Float): Int {
        val len = text?.length ?: 0
        if (len <= 0) return 0
        return getOffsetForPosition(x, y).coerceIn(0, len)
    }

    private fun dpToPx(dp: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, resources.displayMetrics
        )
    }
}
