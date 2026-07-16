package com.lx.simplescanner.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader

/**
 * ImagePipeline 烟雾测试：原图/增强 两种 Mode 都应返回非空 Bitmap。
 */
@RunWith(AndroidJUnit4::class)
class ImagePipelineTest {

    init {
        assertTrue("OpenCV must be loaded", OpenCVLoader.initLocal())
    }

    @Test
    fun process_originalMode_returnsInput() = runBlocking {
        val src = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val pipeline = ImagePipeline()
        val out = pipeline.process(src, ImagePipeline.Mode.ORIGINAL).bitmap
        assertEquals(100, out.width)
        assertEquals(100, out.height)
        out.recycle()
        src.recycle()
    }

    @Test
    fun process_enhancedMode_returnsNonEmpty() = runBlocking {
        val src = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        // 白底 + 中央红块
        src.eraseColor(Color.WHITE)
        for (x in 80 until 120) for (y in 80 until 120) src.setPixel(x, y, Color.RED)

        val pipeline = ImagePipeline()
        val out = pipeline.process(src, ImagePipeline.Mode.ENHANCED) { _, _ -> }.bitmap
        assertNotNull(out)
        assertEquals(200, out.width)
        assertEquals(200, out.height)
        out.recycle()
        src.recycle()
    }

    @Test
    fun process_progressCallback_fires() = runBlocking {
        val src = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.WHITE)
        val steps = mutableListOf<String>()
        val pipeline = ImagePipeline()
        pipeline.process(src, ImagePipeline.Mode.ENHANCED) { _, msg -> steps += msg }
        assertTrue("progress steps should be non-empty, got: $steps", steps.isNotEmpty())
        assertEquals("完成", steps.last())
    }

    /**
     * 真实场景烟雾测试：深色背景 + 浅色纸张 + 黑色细文字 + 中央小红色印章。
     * 验证：
     *  - 检测到的是整张纸（≈180px），而不是 24px 的小印章/色块；
     *  - 增强结果白底、黑字、红色印章被保留。
     * 断言基于整图像素统计，不依赖透视变换后的精确坐标，避免脆断。
     */
    @Test
    fun process_realisticDocument_detectsPaperNotStamp() = runBlocking {
        val size = 240
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint().apply { isAntiAlias = false }
        // 深色背景
        canvas.drawColor(Color.rgb(40, 40, 40))
        // 浅色纸张 180x180 @ (30,30)，占整图 ≈ 56%（超过 MIN_DOC_AREA_RATIO=0.5）
        paint.color = Color.rgb(235, 235, 235)
        canvas.drawRect(30f, 30f, 210f, 210f, paint)
        // 黑色细文字
        paint.color = Color.BLACK
        for (y in listOf(70, 100, 130, 160)) {
            canvas.drawRect(60f, y.toFloat(), 180f, (y + 4).toFloat(), paint)
        }
        // 中央红色印章 24x24（小色块：应被保留，但不应被当作文档边界）
        paint.color = Color.RED
        canvas.drawRect(108f, 108f, 132f, 132f, paint)

        val pipeline = ImagePipeline()
        val out = pipeline.process(bmp, ImagePipeline.Mode.ENHANCED) { _, _ -> }.bitmap
        try {
            assertNotNull(out)
            // 关键：没有裁到 24px 的小印章，也没有裁到其它极小色块
            assertTrue(
                "output too small (${out.width}x${out.height}); likely cropped to a small block instead of the paper",
                out.width >= 120 && out.height >= 120
            )

            // 内容统计（不依赖透视变换后的精确坐标）
            var light = 0
            var dark = 0
            var red = 0
            val px = IntArray(out.width * out.height)
            out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
            for (c in px) {
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                if (r > 200 && g > 200 && b > 200) light++
                else if (r < 60 && g < 60 && b < 60) dark++
                if (r > 200 && g < 80 && b < 80) red++
            }
            assertTrue("enhanced output should contain white paper, got light=$light", light > 1000)
            assertTrue("enhanced output should contain black text, got dark=$dark", dark > 50)
            assertTrue("enhanced output should preserve red stamp, got red=$red", red > 50)
        } finally {
            out.recycle()
            bmp.recycle()
        }
    }
}
