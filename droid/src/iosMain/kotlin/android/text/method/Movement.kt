package android.text.method

import android.text.Layout
import android.text.Spannable
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.TextView

/** What a TextView hands its key and touch events to; the part of Android's interface the text widgets use. */
interface MovementMethod {
    fun initialize(widget: TextView, text: Spannable) {}
    fun onKeyDown(widget: TextView, text: Spannable, keyCode: Int, event: KeyEvent): Boolean = false
    fun onKeyUp(widget: TextView, text: Spannable, keyCode: Int, event: KeyEvent): Boolean = false
    fun onTakeFocus(widget: TextView, text: Spannable, direction: Int) {}
    fun onTouchEvent(widget: TextView, text: Spannable, event: MotionEvent): Boolean = false
    fun canSelectArbitrarily(): Boolean = false
}

open class BaseMovementMethod : MovementMethod

/** The movement method of a text that scrolls: here it only marks the widget (a scrolling TextView is not implemented). */
open class ScrollingMovementMethod : BaseMovementMethod() {
    companion object {
        private val instance = ScrollingMovementMethod()
        fun getInstance(): MovementMethod = instance
    }
}

/** Makes the ClickableSpans of a text answer taps. */
open class LinkMovementMethod : ScrollingMovementMethod() {
    /**
     * The ClickableSpan under the point (x, y) of `layout`'s own coordinates (the view's padding already taken off), or
     * null. Chosen by Layout.getOffsetForHorizontal on the touched line, as Android's LinkMovementMethod does.
     */
    fun clickableSpanAt(layout: Layout, text: Spanned, x: Float, y: Float): ClickableSpan? {
        if (x < 0f || y < 0f || y > layout.height) return null
        val line = layout.getLineForVertical(y.toInt())
        if (x < layout.getLineLeft(line) || x > layout.getLineRight(line)) return null
        val off = layout.getOffsetForHorizontal(line, x)
        val links = text.getSpans(off, off, ClickableSpan::class.java)
        return links.firstOrNull()
    }

    /** A tap lifted at (x, y): runs the link under it, true if there was one. */
    fun onTouchUp(widget: View, layout: Layout, text: Spanned, x: Float, y: Float): Boolean {
        val link = clickableSpanAt(layout, text, x, y) ?: return false
        link.onClick(widget)
        return true
    }

    /** A link goes down and up under the finger: DOWN takes the touch, UP runs the link. */
    override fun onTouchEvent(widget: TextView, text: Spannable, event: MotionEvent): Boolean {
        val action = event.actionMasked
        if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_DOWN) return false
        val layout = widget.layout ?: return false
        val x = event.x - widget.totalPaddingLeft + widget.scrollX
        val y = event.y - widget.totalPaddingTop - widget.textOffsetY() + widget.scrollY
        val link = clickableSpanAt(layout, text, x, y) ?: return false
        if (action == MotionEvent.ACTION_UP) link.onClick(widget)
        return true
    }

    companion object {
        private val instance = LinkMovementMethod()
        fun getInstance(): MovementMethod = instance
    }
}
