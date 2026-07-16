package com.lx.simplescanner.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.lx.simplescanner.SimpleScannerApp
import java.io.InputStream

/** Bitmap 通用工具 */

/** 限制最长边为 [maxEdge] 像素，等比缩放。 */
fun Bitmap.scaledToMaxEdge(maxEdge: Int): Bitmap {
    val longer = maxOf(width, height)
    if (longer <= maxEdge) return this
    val ratio = maxEdge.toFloat() / longer
    val newW = (width * ratio).toInt().coerceAtLeast(1)
    val newH = (height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(this, newW, newH, true)
}

/**
 * 读取 [uri] 的 EXIF 方向（1..8，见 [ExifInterface] 常量）。
 * 失败或无法读取时返回 [ExifInterface.ORIENTATION_NORMAL]。
 */
fun readExifOrientation(uri: Uri): Int = try {
    SimpleScannerApp.appContext.contentResolver.openInputStream(uri).use { input: InputStream? ->
        if (input == null) ExifInterface.ORIENTATION_NORMAL
        else ExifInterface(input).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }
} catch (e: Exception) {
    ExifInterface.ORIENTATION_NORMAL
}

/** 读取文件路径的 EXIF 方向（1..8）。失败返回 [ExifInterface.ORIENTATION_NORMAL]。 */
fun readExifOrientationFromFile(path: String): Int = try {
    ExifInterface(path).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL
    )
} catch (e: Exception) {
    ExifInterface.ORIENTATION_NORMAL
}

/**
 * 按 EXIF 方向 [orientation]（1..8）修正 [src] 的方向，支持镜像方向。
 * 若需要旋转/翻转，返回新的 Bitmap 并回收 [src]；若无需变换（NORMAL 或非法值）直接返回 [src]。
 * 返回的 Bitmap 由调用方负责 recycle。
 */
fun applyExifOrientation(src: Bitmap, orientation: Int): Bitmap {
    if (orientation <= ExifInterface.ORIENTATION_NORMAL || orientation > 8) return src
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.setRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.setRotate(-90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
    }
    val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
    if (out !== src) src.recycle()
    return out
}

/** 解码 [uri] 为 Bitmap，启用 inSampleSize 控制内存，并应用 EXIF 方向。 */
fun decodeBitmapFromUri(
    uri: Uri,
    maxEdge: Int = 2048,
): Bitmap? {
    val resolver = SimpleScannerApp.appContext.contentResolver

    // 第一次：只读尺寸
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val (w, h) = bounds.outWidth to bounds.outHeight
    if (w <= 0 || h <= 0) return null

    // 第二次：按 inSampleSize 解码
    val sample = calculateInSampleSize(w, h, maxEdge)
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        ?: return null
    return transform(decoded, readExifOrientation(uri), maxEdge)
}

/**
 * 从本地文件路径解码 Bitmap，并应用 EXIF 方向。
 *
 * 相册导入/原图 JPEG 常带 EXIF 旋转信息，[BitmapFactory.decodeFile] 不会自动
 * 套用，因此这里统一读取并旋转，避免文档被横着处理/存 PDF。
 */
fun decodeBitmapFromFile(
    path: String,
    maxEdge: Int = 2048,
): Bitmap? {
    val orientation = readExifOrientationFromFile(path)

    // 第一次：只读尺寸
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val (w, h) = bounds.outWidth to bounds.outHeight
    if (w <= 0 || h <= 0) return null

    // 第二次：按 inSampleSize 解码并旋转
    val sample = calculateInSampleSize(w, h, maxEdge)
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(path, opts) ?: return null
    return transform(decoded, orientation, maxEdge)
}

/**
 * 对解码后的 [src] 依次应用 EXIF [orientation] 与等比缩放（最长边 [maxEdge]）。
 * 中间 Bitmap 在不再需要时被回收；最终返回的 Bitmap 由调用方负责 recycle。
 */
private fun transform(src: Bitmap, orientation: Int, maxEdge: Int): Bitmap {
    val oriented = applyExifOrientation(src, orientation)
    val scaled = oriented.scaledToMaxEdge(maxEdge)
    if (scaled !== oriented) oriented.recycle()
    return scaled
}

/** 计算 inSampleSize 使解码后的尺寸 ≥ [maxEdge] / 2 且 ≤ [maxEdge] * 2 */
private fun calculateInSampleSize(w: Int, h: Int, maxEdge: Int): Int {
    var sample = 1
    val longer = maxOf(w, h)
    while (longer / sample > maxEdge * 2) sample *= 2
    return sample
}
