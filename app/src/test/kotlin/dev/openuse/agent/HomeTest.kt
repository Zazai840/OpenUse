package dev.openuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException

/**
 * Intent: the home screen's inbox swipes (owner's ask: right approves, left denies after a confirmation), urgent-first order
 * (plan answer: everything waiting, urgent first), the app drawer's search (plan answer: all apps A to Z with search) and the held task when the Mac is off (plan answer: hold and send when the relay is back).
 */
class HomeTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun item(id: Int, created: Long, expires: Long? = null) =
        Item(id, "k$id", "send", "com.chat", "Send reply", "hi", created, Status.PENDING, expires)

    @Test fun dragPastAThirdOfTheCardDecidesBySide() {
        assertEquals(Home.Swipe.APPROVE, Home.swipe(120f, 340f))
        assertEquals(Home.Swipe.DENY, Home.swipe(-120f, 340f))
    }

    @Test fun shortDragSpringsBack() {
        assertEquals(Home.Swipe.NONE, Home.swipe(118f, 340f))
        assertEquals(Home.Swipe.NONE, Home.swipe(-118f, 340f))
        assertEquals(Home.Swipe.NONE, Home.swipe(500f, 0f))
    }

    @Test fun urgentItemsComeFirstSoonestLapseFirst() {
        val ordered = Home.order(listOf(item(1, 100), item(2, 200, expires = 9_000), item(3, 150, expires = 5_000), item(4, 120)))
        assertEquals(listOf(3, 2, 1, 4), ordered.map { it.id })
    }

    @Test fun searchFiltersByNameAnyCaseAndListsAToZ() {
        val apps = listOf(AppEntry("Clock", "com.clock", "A"), AppEntry("Camera", "com.cam", "B"), AppEntry("calculator", "com.calc", "C"), AppEntry("Maps", "com.maps", "D"))
        assertEquals(listOf("calculator", "Camera", "Clock", "Maps"), Home.filterApps(apps, "").map { it.label })
        assertEquals(listOf("calculator", "Camera", "Clock"), Home.filterApps(apps, " C ").map { it.label })
        assertEquals(emptyList<AppEntry>(), Home.filterApps(apps, "zzz"))
    }

    @Test fun aTaskIsHeldOnAnyFailureBeforeTheRelayAcceptsExceptOwnerFixableOnes() {
        val offline = listOf(ConnectException("refused"), SocketTimeoutException("connect timed out"), IOException("unexpected end of stream"), RelayStatus(409), RelayStatus(502))
        for (e in offline) assertTrue(e.toString(), TaskRunner.holdable(e))
        for (e in listOf(RelayStatus(400), RelayStatus(401), NoRelayToken())) assertFalse(e.toString(), TaskRunner.holdable(e))
    }

    @Test fun oneTaskIsHeldUntilClearedAndSurvivesARestart() {
        val file = tmp.newFile("held_task").also { it.delete() }
        assertNull(HeldTask(file).text())
        assertTrue(HeldTask(file).hold("Set an alarm for 7:30"))
        assertFalse(HeldTask(file).hold("Call Mum"))
        assertEquals("Set an alarm for 7:30", HeldTask(file).text())
        HeldTask(file).clear()
        assertNull(HeldTask(file).text())
    }
}
