// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental

import net.opcontrol.parental.storage.RemoteCameraSwitchDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Job45CameraSwitchTest {
    @Test
    fun camera_switch_dto_and_wiring_are_present() {
        val dto = RemoteCameraSwitchDto("s1", "back")
        assertEquals("s1", dto.sessionId)
        assertEquals("back", dto.cameraFacing)
        val root = listOf(File("src/main"), File("android/app/src/main")).first { it.exists() }
        val manager = File(root, "java/net/opcontrol/parental/service/RemoteSessionManager.kt").readText()
        assertTrue(manager.contains("fun switchCamera("))
        assertTrue(manager.contains("facingGeneration"))
        assertTrue(manager.contains("startCameraCapture"))
        assertTrue(manager.contains("RemoteViewPolicy.normalizeFacing"))
        val connection = File(root, "java/net/opcontrol/parental/service/ConnectionService.kt").readText()
        assertTrue(connection.contains("RemoteCameraSwitch"))
        assertTrue(connection.contains("switchCamera"))
        val methods = File(root, "java/net/opcontrol/parental/storage/DeviceHubMethods.kt").readText()
        assertTrue(methods.contains("RemoteCameraSwitch"))
    }
}
