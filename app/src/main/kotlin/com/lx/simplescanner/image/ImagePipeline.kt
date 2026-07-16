package com.lx.simplescanner.image

import android.graphics.Bitmap
import com.lx.simplescanner.util.MatExt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencv.core.Mat

/**
 * 图像处理管线：编排"边缘检测 → 透视矫正 → 底色矫正 → 颜色保留"。
 *
 * 入口 [process] 接受 [Bitmap] 和 [Mode]，输出 [ProcessResult]（含结果 Bitmap
 * 与该页是否成功检测到文档边缘）。
 * 全程在 [Dispatchers.Default] 执行，通过 [onProgress] 反馈 (0..1, 步骤说明)。
 *
 * 资源：每次 process 内部创建并释放 Mat；输入 Bitmap 不被修改。
 * 输出 Bitmap 是不透明的 ARGB_8888。
 */
class ImagePipeline {

    enum class Mode { ORIGINAL, ENHANCED }

    /** 增强结果：输出 Bitmap + 是否成功检测到文档边缘（false = 兜底原图）。 */
    data class ProcessResult(
        val bitmap: Bitmap,
        val edgeDetected: Boolean,
    )

    private data class EnhanceResult(
        val mat: Mat,
        val edgeDetected: Boolean,
    )

    suspend fun process(
        original: Bitmap,
        mode: Mode,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): ProcessResult = withContext(Dispatchers.Default) {
        onProgress(0.02f, "准备")
        val input = original.copy(Bitmap.Config.ARGB_8888, false)

        when (mode) {
            Mode.ORIGINAL -> {
                onProgress(1.0f, "完成")
                ProcessResult(input, edgeDetected = true)
            }
            Mode.ENHANCED -> {
                val src = MatExt.bitmapToMat(input)
                try {
                    val result = enhance(src, onProgress)
                    try {
                        val outBitmap = MatExt.matToBitmap(result.mat)
                        // 增强完整结束（progress = 1.0f），放在 matToBitmap 成功之后、
                        // result.mat.release() 之前，保证调用方在拿到结果时已收到完成事件。
                        onProgress(1.0f, "完成")
                        ProcessResult(outBitmap, result.edgeDetected)
                    } finally {
                        result.mat.release()
                    }
                } finally {
                    // 无论 enhance / matToBitmap 是否正常返回，都要释放内部资源
                    src.release()
                    input.recycle()
                }
            }
        }
    }

    /**
     * 完整增强管线：检测 → 矫正 → 二值化 → 颜色保留。
     * 内部释放所有中间 Mat；返回的 [EnhanceResult.mat] 由调用方负责 release。
     */
    private fun enhance(
        src: Mat,
        onProgress: (Float, String) -> Unit
    ): EnhanceResult {
        // 1. 检测 4 角点
        onProgress(0.10f, "检测边缘")
        val quad = DocumentDetector.detect(src)
        val edgeDetected = quad != null
        val effective = quad ?: DocumentDetector.Quad.entireImage(src.cols(), src.rows())

        // 2. 透视矫正
        onProgress(0.30f, "矫正透视")
        val warped = PerspectiveCorrector.correct(src, effective)

        // 3. 二值化
        onProgress(0.55f, "去底色")
        val bw = try {
            Binarizer.binarize(warped)
        } catch (e: Exception) {
            warped.release()
            throw e
        }

        // 4. 颜色保留 + 合成
        onProgress(0.80f, "保留颜色")
        val combined = try {
            ColorPreserver.combine(warped, bw)
        } catch (e: Exception) {
            warped.release()
            bw.release()
            throw e
        }

        warped.release()
        bw.release()
        return EnhanceResult(combined, edgeDetected)
    }
}
