package com.lx.simplescanner.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.lx.simplescanner.SimpleScannerApp
import com.lx.simplescanner.util.decodeBitmapFromFile
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

/**
 * 多页 PDF 生成器（PDFBox-Android）。
 *
 * 逐页从文件解码并嵌入，避免在内存中同时持有所有页面 Bitmap（多页全分辨率
 * 会 OOM）。每页等比缩放至 A4 居中放置，并以 JPEG 嵌入（体积远小于 PNG）。
 *
 * 失败策略：任何一页解码失败都会立即抛 [IOException]（含文件名），且不会写出
 * 不完整的 PDF（在循环外才执行 [PDDocument.save]，失败前已删除旧输出）。
 */
object PdfBuilder {

    private const val A4_PT_WIDTH = 595f
    private const val A4_PT_HEIGHT = 842f
    private const val MARGIN_PT = 24f
    private const val JPEG_QUALITY = 85
    /**
     * 单页解码的最大边长（像素），控制内存与清晰度平衡。
     *
     * 取值依据：A4 文档扫描常见印刷字号约 8~12pt；以 300 DPI 折算单页约
     * 2480×3508px。受限于移动端内存，逐页顺序处理时单页驻留的 Bitmap 约为
     * maxEdge² × 4 字节（ARGB_8888）。取 2048 在主流机型上内存可控，
     * 对 10~30 页 PDF 稳定不 OOM；小字若仍偏糊可在真机压测后上调至 2400~3000。
     */
    private const val MAX_EDGE = 2048

    private var initialized = false

    /**
     * 将 [files]（图片路径）合并为多页 PDF，写入 [outFile]。
     * 每页按需解码并立即回收，内存占用恒定。
     * @throws IOException 任意一页解码失败时抛出（含文件名），且不生成不完整 PDF。
     */
    suspend fun build(files: List<File>, outFile: File): File = withContext(Dispatchers.IO) {
        require(files.isNotEmpty()) { "files is empty" }
        // 先清理上次可能残留的输出，避免失败时留下伪完整文件
        if (outFile.exists()) outFile.delete()
        outFile.parentFile?.mkdirs()

        ensureInit()
        PDDocument().use { doc ->
            files.forEachIndexed { index, file ->
                val bitmap = decodeBitmapFromFile(file.absolutePath, MAX_EDGE)
                    ?: throw IOException(
                        "第 ${index + 1} 页解码失败，已取消 PDF 生成（文件：${file.name}）"
                    )
                try {
                    addPage(doc, bitmap)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            }
            // 仅在全部页面成功后才落盘
            doc.save(outFile)
        }
        outFile
    }

    private fun addPage(doc: PDDocument, bitmap: Bitmap) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)

        val img = createImage(doc, bitmap)
        val (drawW, drawH) = scaleToFit(
            img.width.toFloat(),
            img.height.toFloat(),
            A4_PT_WIDTH - MARGIN_PT * 2,
            A4_PT_HEIGHT - MARGIN_PT * 2
        )
        val x = (A4_PT_WIDTH - drawW) / 2f
        val y = (A4_PT_HEIGHT - drawH) / 2f

        PDPageContentStream(doc, page).use { cs ->
            cs.drawImage(img, x, y, drawW, drawH)
        }
    }

    /** 以 JPEG 编码嵌入（扫描件用 JPEG 体积远小于 PNG，肉眼无差）。 */
    private fun createImage(doc: PDDocument, bitmap: Bitmap): PDImageXObject {
        // 透明 PNG 转 JPEG 会变成黑底，先合成到白底上再编码。
        val toEncode = if (bitmap.hasAlpha()) compositeOnWhite(bitmap) else bitmap
        try {
            val jpegBytes = ByteArrayOutputStream().use { baos ->
                val ok = toEncode.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, baos)
                require(ok) { "JPEG 编码失败（图片过大或格式不支持）" }
                baos.toByteArray()
            }
            return PDImageXObject.createFromByteArray(doc, jpegBytes, "page")
        } finally {
            if (toEncode !== bitmap && !toEncode.isRecycled) toEncode.recycle()
        }
    }

    /** 把可能带透明通道的 Bitmap 绘制到白色背景上，避免 JPEG 黑底。 */
    private fun compositeOnWhite(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, null)
        return out
    }

    /** 等比缩放到 (maxW, maxH) 内。 */
    private fun scaleToFit(srcW: Float, srcH: Float, maxW: Float, maxH: Float): Pair<Float, Float> {
        if (srcW <= 0 || srcH <= 0) return maxW to maxH
        val ratio = if (maxW / srcW <= maxH / srcH) maxW / srcW else maxH / srcH
        return srcW * ratio to srcH * ratio
    }

    /** PDFBox 资源（字体等）初始化；图片型 PDF 即使失败也可正常生成，故吞掉异常。 */
    @Synchronized
    private fun ensureInit() {
        if (initialized) return
        initialized = true
        runCatching { PDFBoxResourceLoader.init(SimpleScannerApp.appContext) }
    }
}
