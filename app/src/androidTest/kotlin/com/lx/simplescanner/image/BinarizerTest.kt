package com.lx.simplescanner.image

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.opencv.android.OpenCVLoader
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar

/**
 * Binarizer instrumented test：必须在 Android 设备/模拟器上跑。
 *
 * 测试策略：
 *  1. 构造一张 100x100 的 Mat，背景 = 白色 (255)
 *  2. 画几条 2px 黑色横线，模拟"细笔画文字"
 *     —— 注意不能用大块实心黑（如 40x40），自适应阈值以局部邻域均值作阈值，
 *        大块实心黑的内部邻域也是黑，会被反向判为背景（白）；而真实文档的文字是细笔画，
 *        自适应阈值会正确把它们判为黑。测试样本应贴近真实文字形态。
 *  3. 调 Binarizer.binarize
 *  4. 断言：背景区域转为接近 255（白），笔画（前景）转为接近 0（黑）
 */
@RunWith(AndroidJUnit4::class)
class BinarizerTest {

    init {
        // 触发 OpenCV 加载
        assertTrue("OpenCV must be loaded", OpenCVLoader.initLocal())
    }

    @Test
    fun binarize_producesWhiteBackgroundAndBlackForeground() {
        // 100x100 全白（255）作为底
        val src = Mat(100, 100, CvType.CV_8UC4, Scalar(255.0, 255.0, 255.0, 255.0))
        // 画三条 2px 黑色横线（x:20..80），模拟细笔画文字
        for (y in listOf(25, 50, 75)) {
            val roi = Mat(src, org.opencv.core.Rect(20, y, 60, 2))
            roi.setTo(Scalar(0.0, 0.0, 0.0, 255.0))
            roi.release()
        }

        val out = Binarizer.binarize(src, blockSize = 15, c = 10.0)
        try {
            assertEquals(100, out.rows())
            assertEquals(100, out.cols())
            assertEquals(4, out.channels())

            // 检查背景（左上角 (5, 5)）接近白色
            val bgPixel = ByteArray(4)
            out.get(5, 5, bgPixel)
            val bgGray = bgPixel[0].toInt() and 0xFF

            // 检查笔画中心（如第二条线 y=50 上的 (50, 50)）为黑色
            val fgPixel = ByteArray(4)
            out.get(50, 50, fgPixel)
            val fgGray = fgPixel[0].toInt() and 0xFF

            assertTrue("Background should be near 255, was $bgGray", bgGray > 200)
            assertTrue("Foreground (thin stroke) should be near 0, was $fgGray", fgGray < 50)
        } finally {
            out.release()
            src.release()
        }
    }
}
