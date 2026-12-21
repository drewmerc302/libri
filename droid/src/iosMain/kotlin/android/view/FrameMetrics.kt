package android.view

/**
 * One frame's times, as Window.OnFrameMetricsAvailableListener hears them. droid draws a frame in one pass (layout and
 * drawing the tree into the host's canvas), so a frame's [TOTAL_DURATION] is that pass, its [INTENDED_VSYNC_TIMESTAMP]
 * when the pass began (uptime clock, ns), and its [DEADLINE] the display's frame interval. Metrics droid has no
 * separate time for read 0.
 */
class FrameMetrics internal constructor(
    private val start: Long,
    private val total: Long,
    private val deadline: Long,
    private val first: Boolean,
) {
    fun getMetric(id: Int): Long = when (id) {
        TOTAL_DURATION, DRAW_DURATION -> total
        DEADLINE -> deadline
        FIRST_DRAW_FRAME -> if (first) 1L else 0L
        INTENDED_VSYNC_TIMESTAMP, VSYNC_TIMESTAMP -> start
        else -> 0L
    }

    companion object {
        const val UNKNOWN_DELAY_DURATION = 0
        const val INPUT_HANDLING_DURATION = 1
        const val ANIMATION_DURATION = 2
        const val LAYOUT_MEASURE_DURATION = 3
        const val DRAW_DURATION = 4
        const val SYNC_DURATION = 5
        const val COMMAND_ISSUE_DURATION = 6
        const val SWAP_BUFFERS_DURATION = 7
        const val TOTAL_DURATION = 8
        const val FIRST_DRAW_FRAME = 9
        const val INTENDED_VSYNC_TIMESTAMP = 10
        const val VSYNC_TIMESTAMP = 11
        const val GPU_DURATION = 12
        const val DEADLINE = 13
    }
}
