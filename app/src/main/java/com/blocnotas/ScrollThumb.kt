package com.misapps.blocnotas

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.widget.EditText

class ScrollThumb(c: Context, private val ed: EditText) : View(c) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = c.getColor(R.color.accent) }
    private var hover = false
    private var drag = false
    private var recent = false
    private var grab = 0f
    private val hide = Runnable { recent = false; invalidate() }

    private fun range() = ((ed.layout?.height ?: 0) - (ed.height - ed.totalPaddingTop - ed.totalPaddingBottom)).coerceAtLeast(0)
    private fun track() = height - 16 * d
    private fun size() = (track() * track() / (track() + range())).coerceAtLeast(40 * d)
    private fun top() = 8 * d + (track() - size()) * (ed.scrollY.toFloat() / range()).coerceIn(0f, 1f)

    fun poke() {
        recent = true; invalidate()
        removeCallbacks(hide); postDelayed(hide, 1200)
    }

    override fun onDraw(canvas: Canvas) {
        if (range() == 0 || !(hover || drag || recent)) return
        val wide = hover || drag
        val w = (if (wide) 10 else 4) * d
        val right = width - 4 * d
        if (wide) {
            paint.alpha = 40
            canvas.drawRoundRect(right - w, 8 * d, right, height - 8 * d, w / 2, w / 2, paint)
        }
        paint.alpha = if (wide) 255 else 160
        canvas.drawRoundRect(right - w, top(), right, top() + size(), w / 2, w / 2, paint)
    }

    override fun onHoverEvent(e: MotionEvent): Boolean {
        hover = e.actionMasked != MotionEvent.ACTION_HOVER_EXIT
        invalidate()
        return true
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (range() == 0) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                drag = true
                grab = if (e.y in top()..(top() + size())) e.y - top() else size() / 2
                move(e.y)
            }
            MotionEvent.ACTION_MOVE -> move(e.y)
            else -> { drag = false; poke() }
        }
        return true
    }

    private fun move(y: Float) {
        val free = track() - size()
        if (free > 0) ed.scrollTo(ed.scrollX, (((y - grab - 8 * d) / free).coerceIn(0f, 1f) * range()).toInt())
        invalidate()
    }
}
