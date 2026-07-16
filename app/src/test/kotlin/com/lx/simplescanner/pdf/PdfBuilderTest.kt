package com.lx.simplescanner.pdf

import android.graphics.Bitmap
import com.lx.simplescanner.SimpleScannerApp
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * [PdfBuilder] 单元测试（Robolectric，无需真机）。
 *
 * 验证：逐页从文件构建 PDF、页数正确、产物非空、可重新加载、
 * 解码失败时抛出异常且不残留部分 PDF。
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = SimpleScannerApp::class)
class PdfBuilderTest {

    @Test
    fun build_fromFiles_createsNonEmptyPdf() {
        val ctx = RuntimeEnvironment.getApplication() as SimpleScannerApp
        val dir = ctx.cacheDir
        val f1 = File(dir, "pb_test_1.png")
        val f2 = File(dir, "pb_test_2.png")
        writeBitmap(f1, 100, 140)
        writeBitmap(f2, 120, 160)
        val out = File(dir, "pb_out_${System.nanoTime()}.pdf")

        runBlocking { PdfBuilder.build(listOf(f1, f2), out) }

        assertTrue("PDF 应存在", out.exists())
        assertTrue("PDF 应非空（>100 字节）", out.length() > 100)

        f1.delete()
        f2.delete()
        out.delete()
    }

    @Test
    fun build_fromFiles_pageCountMatchesInput() {
        val ctx = RuntimeEnvironment.getApplication() as SimpleScannerApp
        val dir = ctx.cacheDir
        val files = (1..3).map { i ->
            File(dir, "pb_cnt_$i.png").also { writeBitmap(it, 100 + i * 10, 140) }
        }
        val out = File(dir, "pb_cnt_out_${System.nanoTime()}.pdf")

        runBlocking { PdfBuilder.build(files, out) }

        assertTrue("PDF 应存在", out.exists())
        PDDocument.load(out).use { document ->
            assertEquals("页数应与输入一致", files.size, document.numberOfPages)
        }

        files.forEach { it.delete() }
        out.delete()
    }

    @Test(expected = IllegalArgumentException::class)
    fun build_emptyInput_failsLoudlyAndLeavesNoPartialPdf() {
        val ctx = RuntimeEnvironment.getApplication() as SimpleScannerApp
        val dir = ctx.cacheDir
        val out = File(dir, "pb_empty_out_${System.nanoTime()}.pdf")
        try {
            // 空输入必须“响亮地”失败（require 抛异常），而不是写出伪完整 PDF。
            runBlocking { PdfBuilder.build(emptyList(), out) }
        } finally {
            assertFalse("空输入不应生成任何 PDF 文件", out.exists())
            out.delete()
        }
    }

    private fun writeBitmap(file: File, w: Int, h: Int) {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFFFFFFFF.toInt())
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }
}
