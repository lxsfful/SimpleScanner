package com.lx.simplescanner.camera

import android.view.Surface
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [resolveTargetRotation] 单测：验证不再把角度（0/90/180/270）误当作
 * [Surface.ROTATION_*] 常量（0/1/2/3）传给 setTargetRotation。
 */
class CameraControllerTest {

    @Test
    fun nullRotation_defaultsTo0() =
        assertEquals(Surface.ROTATION_0, resolveTargetRotation(null))

    @Test
    fun rotation0_passesThrough() =
        assertEquals(Surface.ROTATION_0, resolveTargetRotation(Surface.ROTATION_0))

    @Test
    fun rotation90_passesThrough() =
        assertEquals(Surface.ROTATION_90, resolveTargetRotation(Surface.ROTATION_90))

    @Test
    fun rotation180_passesThrough() =
        assertEquals(Surface.ROTATION_180, resolveTargetRotation(Surface.ROTATION_180))

    @Test
    fun rotation270_passesThrough() =
        assertEquals(Surface.ROTATION_270, resolveTargetRotation(Surface.ROTATION_270))

    @Test
    fun invalidRotation_defaultsTo0() =
        assertEquals(Surface.ROTATION_0, resolveTargetRotation(42))
}
