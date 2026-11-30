package com.pose.optimizer

import java.util.concurrent.atomic.AtomicLong

/** A cancelled request cannot clear the busy state of a request in the next session. */
class FeedbackGate {
    private val sequence = AtomicLong(0)
    private val active = AtomicLong(0)

    val isBusy: Boolean get() = active.get() != 0L

    fun begin(): Long? {
        val id = sequence.incrementAndGet()
        return if (active.compareAndSet(0, id)) id else null
    }

    fun isActive(id: Long): Boolean = active.get() == id
    fun finish(id: Long) { active.compareAndSet(id, 0) }
    fun cancel() { active.set(0) }
}
