package com.lx.simplescanner.storage

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [ScanRepository] 纯逻辑单元测试（不依赖 OpenCV）。
 *
 * 覆盖：addFromPath / remove / toggleEnhanced / reorder（含越界 no-op）。
 * enhanceAll / enhanceOne 需要 OpenCV native，留给设备测试。
 */
@RunWith(RobolectricTestRunner::class)
class ScanRepositoryTest {

    @Before fun setUp() = ScanRepository.reset()
    @After fun tearDown() = ScanRepository.reset()

    @Test fun addFromPath_addsSinglePage() {
        ScanRepository.addFromPath("/tmp/a.jpg")
        assertEquals(1, ScanRepository.pages.value.size)
        assertEquals("/tmp/a.jpg", ScanRepository.pages.value[0].originalPath)
    }

    @Test fun remove_filtersOutPageById() {
        ScanRepository.addFromPath("/tmp/a.jpg")
        ScanRepository.addFromPath("/tmp/b.jpg")
        val id = ScanRepository.pages.value[0].id
        ScanRepository.remove(id)
        assertEquals(1, ScanRepository.pages.value.size)
        assertEquals("/tmp/b.jpg", ScanRepository.pages.value[0].originalPath)
    }

    @Test fun toggleEnhanced_flipsFlag() {
        ScanRepository.addFromPath("/tmp/a.jpg")
        val id = ScanRepository.pages.value[0].id
        assertFalse(ScanRepository.pages.value[0].isEnhanced)
        ScanRepository.toggleEnhanced(id)
        assertTrue(ScanRepository.pages.value[0].isEnhanced)
        ScanRepository.toggleEnhanced(id)
        assertFalse(ScanRepository.pages.value[0].isEnhanced)
    }

    @Test fun reorder_movesItemFromTo() {
        ScanRepository.addFromPath("/tmp/a.jpg")
        ScanRepository.addFromPath("/tmp/b.jpg")
        ScanRepository.addFromPath("/tmp/c.jpg")
        // reorder(0, 2)：把第 0 项（a）移动到第 2 个位置 → [b, c, a]
        ScanRepository.reorder(0, 2)
        val after = ScanRepository.pages.value.map { it.originalPath }
        assertEquals(listOf("/tmp/b.jpg", "/tmp/c.jpg", "/tmp/a.jpg"), after)
    }

    @Test fun reorder_outOfBounds_isNoOp() {
        ScanRepository.addFromPath("/tmp/a.jpg")
        ScanRepository.addFromPath("/tmp/b.jpg")
        val before = ScanRepository.pages.value.map { it.originalPath }
        ScanRepository.reorder(0, 9)
        assertEquals(before, ScanRepository.pages.value.map { it.originalPath })
    }
}
