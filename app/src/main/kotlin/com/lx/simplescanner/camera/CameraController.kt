package com.lx.simplescanner.camera

import android.content.Context
import android.view.Display
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.lx.simplescanner.storage.FileManager
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * CameraX 封装：负责绑定 Preview + ImageCapture 到 [LifecycleOwner]。
 *
 * 用法：
 * ```
 * val controller = remember { CameraController(context) }
 * AndroidView({ controller.previewView }, modifier)
 * LaunchedEffect(Unit) { controller.bind(lifecycleOwner) }
 * val file = controller.takePhoto()
 * ```
 */
class CameraController(private val context: Context) {

    val previewView = PreviewView(context).apply {
        scaleType = PreviewView.ScaleType.FILL_CENTER
        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    }

    private var imageCapture: ImageCapture? = null
    private val mainExecutor: Executor = ContextCompat.getMainExecutor(context)

    /** 绑定到 lifecycle。重复调用会先解绑。 */
    suspend fun bind(lifecycleOwner: LifecycleOwner) {
        val provider = awaitProvider()
        provider.unbindAll()

        val preview = Preview.Builder().build().apply {
            setSurfaceProvider(previewView.surfaceProvider)
        }
        // 按当前屏幕旋转设置拍照目标旋转，避免保存的 JPEG 方向错误。
        // 注意：setTargetRotation 接收的是 Surface.ROTATION_* 常量（0/1/2/3），
        // 而不是角度值（0/90/180/270）。
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setJpegQuality(90)
            .setTargetRotation(resolveTargetRotation(previewView.display?.rotation))
            .build()

        provider.bindToLifecycle(
            lifecycleOwner,
            CameraSelector.DEFAULT_BACK_CAMERA,
            preview,
            capture
        )
        imageCapture = capture
    }

    /**
     * 拍照并写入 cache 中的 JPEG 文件。
     * 成功返回文件；失败抛异常。
     */
    suspend fun takePhoto(): File {
        val capture = imageCapture ?: error("CameraController not bound")
        // 拍照前用当前屏幕旋转刷新目标旋转，处理 bind 之后发生的屏幕旋转。
        capture.targetRotation = resolveTargetRotation(previewView.display?.rotation)
        val file = FileManager.newCaptureFile()
        val output = ImageCapture.OutputFileOptions.Builder(file).build()

        return suspendCancellableCoroutine { cont ->
            capture.takePicture(
                output,
                mainExecutor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        cont.resume(file)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        cont.resumeWithException(exception)
                    }
                }
            )
        }
    }

    private suspend fun awaitProvider(): ProcessCameraProvider =
        suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, mainExecutor)
        }
}

/**
 * 从 [Display.rotation]（即 [Surface.ROTATION_0]..[Surface.ROTATION_270] 之一）
 * 解析 ImageCapture 需要的目标旋转常量。
 *
 * 该值必须是 [Surface.ROTATION_*] 常量，而非角度（0/90/180/270）。
 * 非法值或 null 统一回退到 [Surface.ROTATION_0]。
 */
internal fun resolveTargetRotation(rawRotation: Int?): Int {
    return when (rawRotation) {
        Surface.ROTATION_0,
        Surface.ROTATION_90,
        Surface.ROTATION_180,
        Surface.ROTATION_270 -> rawRotation
        else -> Surface.ROTATION_0
    }
}
