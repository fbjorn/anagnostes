package cc.fbjorn.anagnostes.reader

import android.os.SystemClock
import cc.fbjorn.anagnostes.data.db.ReadingSessionDao
import cc.fbjorn.anagnostes.data.db.ReadingSessionEntity

/**
 * Measures the time spent reading a book while the reader is on screen and saves it as reading
 * sessions. Time counts from one sign of life (a touch, a key, a page turn) to the next; a gap
 * longer than [IDLE_CAP] counts as [IDLE_CAP], so a screen left on doesn't pile up hours.
 * Coming back within [MERGE_GAP] continues the last session rather than starting a new one.
 */
class ReadingTimer(private val bookId: Long, private val dao: ReadingSessionDao) {
    private var startedAt = 0L
    private var lastActive = 0L
    private var counted = 0L
    private var running = false

    /** The reader came to the foreground. */
    fun start() {
        startedAt = System.currentTimeMillis()
        lastActive = SystemClock.elapsedRealtime()
        counted = 0
        running = true
    }

    /** The user did something: touched the screen, pressed a key, the page changed. */
    fun active() {
        if (!running) return
        val now = SystemClock.elapsedRealtime()
        counted += (now - lastActive).coerceAtMost(IDLE_CAP)
        lastActive = now
    }

    /** The reader left the foreground: closes the stretch of reading, or returns null when nothing was counted. */
    fun stop(): ReadingSessionEntity? {
        if (!running) return null
        active()
        running = false
        if (counted <= 0) return null
        return ReadingSessionEntity(bookId = bookId, startedAt = startedAt, endedAt = System.currentTimeMillis(), duration = counted)
    }

    /** Adds the stretch to the last session when it continues it, else saves it as a new one if long enough. */
    suspend fun save(session: ReadingSessionEntity) = dao.record(session, mergeGap = MERGE_GAP, minDuration = MIN_SESSION)

    private companion object {
        const val IDLE_CAP = 5 * 60_000L
        /** Opening a book for a glance isn't reading (still added when it continues a session). */
        const val MIN_SESSION = 30_000L
        /** The screen went off for a moment, a quick look at a message: still the same session. */
        const val MERGE_GAP = 3 * 60_000L
    }
}
