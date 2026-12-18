package android.window

fun interface OnBackInvokedCallback { fun onBackInvoked() }

/**
 * Who handles "back": callbacks by priority, the latest registered of the highest priority first. The host calls
 * [dispatchBack] for iOS's edge swipe and the Escape key.
 */
class OnBackInvokedDispatcher internal constructor() {
    private class Entry(val priority: Int, val callback: OnBackInvokedCallback)
    private val entries = ArrayList<Entry>()

    fun registerOnBackInvokedCallback(priority: Int, callback: OnBackInvokedCallback) {
        require(priority >= 0) { "Back callbacks need a priority of 0 or more" }
        entries.removeAll { it.callback === callback }
        entries.add(Entry(priority, callback))
    }

    fun unregisterOnBackInvokedCallback(callback: OnBackInvokedCallback) { entries.removeAll { it.callback === callback } }

    val hasCallbacks: Boolean get() = entries.isNotEmpty()

    /** Calls the callback that is next in line; false when none is registered. */
    fun dispatchBack(): Boolean {
        val top = entries.withIndex().maxWithOrNull(compareBy({ it.value.priority }, { it.index }))?.value ?: return false
        top.callback.onBackInvoked()
        return true
    }

    companion object {
        const val PRIORITY_DEFAULT = 0
        const val PRIORITY_OVERLAY = 1000000
    }
}
