package com.therealityteam.videoplayer

import com.therealityteam.videoplayer.player.*
import kotlin.math.atan2
import kotlin.math.min
import org.junit.Assert.*
import org.junit.Test

class ViewingSeatGeometryTest {
    // Angle subtended by the real left and right edges, including the foreshortening of a side seat.
    private fun angle(env: Environment, seat: ViewingSeat, row: SeatDistance, film: Boolean = false): Double {
        val sc = requireNotNull(env.screen)
        val eye = env.seatPose(seat, row)
        val w = if (film) min(sc.width, sc.width / sc.aspect * (16f / 9f)) else sc.width
        val d = (eye.z - sc.z).toDouble()
        return Math.toDegrees(atan2(sc.x - eye.x + w / 2.0, d) - atan2(sc.x - eye.x - w / 2.0, d))
    }

    @Test fun nearGiantScreenKeepsCaptionsInsideTheForwardFieldOfView() {
        val screen = Environments.byId("grand_format")!!.screenPose(ViewingSeat.CENTER, SeatDistance.NEAR)!!
        val visible = screen.captionLanes()
        assertTrue(visible.start > 0f)
        assertTrue(visible.endInclusive < 1f)
        val eyeLine = 0.5f + (screen.y - ScreenPose.STANDING_EYE) / screen.height
        assertEquals(eyeLine, (visible.start + visible.endInclusive) / 2f, 0.0001f)
        assertTrue(visible.endInclusive > visible.start)
        val columns = screen.captionColumns()
        assertTrue(columns.start > 0f && columns.endInclusive < 1f)
        assertTrue(.5f in columns)
        val distantScreen = ScreenPose(0f, ScreenPose.STANDING_EYE, -8f, 0f, 2f, 1f)
        assertEquals(0f..1f, distantScreen.captionLanes())
        assertEquals(0f..1f, distantScreen.captionColumns())
    }

    @Test fun chairsAreRegisteredWithTheEyesAtAllThreeDistances() {
        for (env in Environments.all + Environments.darkCinema) for (seat in env.seatChoices) {
            val angles = SeatDistance.entries.map { distance ->
                val pose = env.seatPose(seat, distance)
                val sc = env.screenPose(seat, distance)!!
                assertEquals(env.screen!!.width * env.scale, sc.width, .0001f)
                assertEquals(0f, sc.x, .0001f)
                if (env.layout?.hasFixedSeating != true) {
                    val chair = env.otherChairs.firstOrNull { it.seat == seat }
                    val delta = env.chairTransform(seat, distance)
                    val rot = SeatPose(0f, 0f, 0f, delta.yaw)
                    val original = rot.stagePoint(chair?.x ?: env.seatX, env.seatY, chair?.z ?: env.seatZ, 1f)
                    assertEquals(pose.x, original[0] + delta.x, .0001f)
                    assertEquals(pose.y, original[1] + delta.y, .0001f)
                    assertEquals(pose.z, original[2] + delta.z, .0001f)
                }
                angle(env, seat, distance)
            }
            assertTrue("${env.id} $seat $angles", angles.zipWithNext().all { (near, far) -> near > far })
        }
    }

    @Test fun recalibratedOutdoorAndSpaceSeatsMatchThePrivateTheater() {
        val privateRoom = Environments.byId("private_theater")!!
        for (id in listOf("village_night", "space_lounge", "desert_camp")) {
            val env = Environments.byId(id)!!
            for (seat in env.seatChoices) {
                assertTrue("$id $seat film width", angle(env, seat, SeatDistance.NEAR, true) >=
                    angle(privateRoom, ViewingSeat.CENTER, SeatDistance.NEAR, true))
                assertTrue("$id $seat far seat", angle(env, seat, SeatDistance.FAR) > 38.0)
            }
            assertTrue("$id centre near", angle(env, ViewingSeat.CENTER, SeatDistance.NEAR) >=
                angle(privateRoom, ViewingSeat.CENTER, SeatDistance.NEAR))
        }
    }

    @Test fun newGiantScreensExtendBeyondAHeadsetViewAndHaveRealChoiceOfSeats() {
        val spaces = Environments.all.filter { it.layout?.hasFixedSeating == true }
        assertEquals(4, spaces.size)
        for (env in spaces) {
            assertTrue(env.seatChoices.size >= 3)
            assertTrue(env.id, angle(env, ViewingSeat.CENTER, SeatDistance.NEAR, true) > 120)
            assertTrue(env.id, angle(env, ViewingSeat.CENTER, SeatDistance.FAR, true) > 65)
        }
    }

    @Test fun lakeHouseAndShipyardUseAllNineAuthoredFurniturePositions() {
        for (id in listOf("alpine_lake_house", "harbor_drydock")) {
            val place = requireNotNull(Environments.byId(id))
            val layout = requireNotNull(place.layout)
            assertEquals(9, layout.places.values.toSet().size)
            for (row in SeatDistance.entries) {
                val anchors = place.seatChoices.map { seat ->
                    val anchor = layout.places.getValue(seat to row)
                    val eye = place.seatPose(seat, row)
                    assertEquals(anchor.x, eye.x, .0001f)
                    assertEquals(anchor.floor, eye.y, .0001f)
                    assertEquals(layout.screen.z + anchor.depth, eye.z, .0001f)
                    val screen = requireNotNull(place.screenPose(seat, row))
                    assertEquals(0f, screen.x, .0001f)
                    assertTrue(screen.z < 0f)
                    anchor
                }
                assertTrue(id, anchors.map { it.depth }.toSet().size > 1)
                if (id == "harbor_drydock") {
                    assertTrue(layout.places.getValue(ViewingSeat.LEFT to row).floor <
                        layout.places.getValue(ViewingSeat.CENTER to row).floor)
                }
            }
        }
    }

    @Test fun invalidOldPreferencesReturnToTheOriginalSeat() {
        assertEquals(SeatDistance.STANDARD, SeatDistance.saved("missing"))
        assertEquals(SeatDistance.STANDARD, SeatDistance.saved(null))
        for (room in Environments.all + Environments.darkCinema) assertEquals(ViewingSeat.CENTER, room.savedSeat("missing"))
    }
}
