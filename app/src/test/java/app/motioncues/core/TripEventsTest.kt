package app.motioncues.core

import org.junit.Assert.*
import org.junit.Test

class TripEventsTest {
    private val s = 1_000_000_000L
    private fun enter(t: Int) = TripEvent(t*s, true, "car")
    private fun exit(t: Int) = TripEvent(t*s, false, "walking")

    @Test fun batchedExitClearsManualBlockEvenWhenAlreadyBackInCar() {
        val events = TripEvents(5*s)
        assertEquals(enter(15), events.accept(20*s, listOf(enter(15), exit(12))))
        assertTrue(events.sawExit)
        assertNull(events.accept(22*s, listOf(exit(13), enter(15))))
        assertFalse(events.sawExit)
    }

    @Test fun oldEnterCannotRestartAfterWalkingOrManualStop() {
        val events = TripEvents()
        assertEquals(exit(60), events.accept(63*s, listOf(enter(35), exit(60))))
        assertNull(TripEvents(events.last).accept(65*s, listOf(enter(59))))
        assertNull(TripEvents(100*s).accept(105*s, listOf(exit(90), enter(99))))
    }

    @Test fun delayedAndFutureNotificationsAreIgnored() {
        val events = TripEvents()
        assertNull(events.accept(150*s, listOf(enter(10), exit(200))))
        assertEquals(enter(149), events.accept(151*s, listOf(enter(149))))
    }

    @Test fun delayedExitStopsOnlyAnOlderRide() {
        val events = TripEvents(10*s)
        assertEquals(exit(20), events.accept(250*s, listOf(exit(20))))
        assertNull(TripEvents(100*s).accept(250*s, listOf(exit(20))))
        assertNull(events.accept(800*s, listOf(exit(90))))
    }

    @Test fun walkingUsesStepTimesAndRejectsDuplicateOrDelayedBursts() {
        val steps = WalkWindow(2*s)
        repeat(12) { assertFalse(steps.add(it*s, 40*s)) }
        repeat(12) { assertFalse(steps.add(41*s, 41*s)) }
        repeat(11) { assertFalse(steps.add((50+it)*s, 62*s)) }
        assertTrue(steps.add(61*s, 62*s))
    }
}
