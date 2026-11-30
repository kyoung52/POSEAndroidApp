package com.pose.optimizer

import org.junit.Assert.*
import org.junit.Test

class FeedbackGateTest {
    @Test fun onlyOneFeedbackRequestCanRun() {
        val gate = FeedbackGate()
        assertFalse(gate.isBusy)
        val first = gate.begin()!!
        assertTrue(gate.isBusy)
        assertNull(gate.begin())
        gate.finish(first)
        assertFalse(gate.isBusy)
    }

    @Test fun stoppedSessionCannotReleaseNewSessionsFeedback() {
        val gate = FeedbackGate()
        val cancelled = gate.begin()!!
        gate.cancel()
        val current = gate.begin()!!
        gate.finish(cancelled) // old coroutine's finally block arrives after restart
        assertTrue(gate.isActive(current))
        assertTrue(gate.isBusy)
        gate.finish(current)
        assertFalse(gate.isBusy)
    }

    @Test fun stoppingInvalidatesFeedbackWaitingForUiDispatch() {
        val gate = FeedbackGate()
        val pending = gate.begin()!!
        gate.cancel()
        assertFalse(gate.isActive(pending))
        gate.finish(pending)
        assertFalse(gate.isBusy)
    }
}
