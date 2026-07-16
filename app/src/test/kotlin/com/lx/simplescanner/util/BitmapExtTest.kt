package com.lx.simplescanner.util

import android.graphics.Bitmap
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * [applyExifOrientation] 的纯逻辑测试（Robolectric 提供真实 Bitmap）。
 * 覆盖 0/90/180/270 旋转、水平镜像、以及 NORMAL/非法值原样返回。
 */
@RunWith(RobolectricTestRunner::class)
class BitmapExtTest {

    @Test
    fun normal_returnsSameInstance() {
        val src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        val out = applyExifOrientation(src, ExifInterface.ORIENTATION_NORMAL)
        assertSame(src, out)
        src.recycle()
    }

    @Test
    fun rotate90_swapsDimensions() {
        val src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val out = applyExifOrientation(src, ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(200, out.width)
        assertEquals(100, out.height)
        assertNotEquals(src, out)
        out.recycle()
    }

    @Test
    fun rotate270_swapsDimensions() {
        val src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val out = applyExifOrientation(src, ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(200, out.width)
        assertEquals(100, out.height)
        out.recycle()
    }

    @Test
    fun rotate180_keepsDimensions() {
        val src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val out = applyExifOrientation(src, ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(100, out.width)
        assertEquals(200, out.height)
        out.recycle()
    }

    @Test
    fun flipHorizontal_preservesDimensionsAndCreatesNewBitmap() {
        val w = 100
        val h = 60
        val src = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        src.setPixel(10, 10, Color.RED)
        val out = applyExifOrientation(src, ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        // 水平翻转保持尺寸；Robolectric 不保证像素级变换，故只校验尺寸与“确实产生了新 Bitmap”
        assertEquals(w, out.width)
        assertEquals(h, out.height)
        assertNotEquals("应基于翻转矩阵生成新 Bitmap（而非原样返回）", src, out)
        out.recycle()
    }

    @Test
    fun invalidOrientation_returnsSameInstance() {
        val src = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        val out = applyExifOrientation(src, 42)
        assertSame(src, out)
        src.recycle()
    }
}
