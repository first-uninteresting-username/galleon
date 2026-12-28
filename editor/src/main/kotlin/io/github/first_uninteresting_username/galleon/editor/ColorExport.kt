package io.github.first_uninteresting_username.galleon.editor

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.HardwareBufferRenderer
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.graphics.Shader
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.media.ImageReader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.min

/** The GPU can draw in any color space with a common formula, but before Android 14 only in sRGB. */
internal fun canColorIn(colorSpace: ColorSpace?) =
    colorSpace == ColorSpace.get(ColorSpace.Named.SRGB) ||
        (Build.VERSION.SDK_INT >= 34 && (colorSpace as? ColorSpace.Rgb)?.transferParameters != null)

/**
 * Changes the colors of [bitmap] on the GPU, in tiles because it may be larger than the GPU allows.
 * Its color space must be one that [canColorIn] accepts.
 */
internal fun applyColors(
    bitmap: Bitmap,
    document: EditDocument,
    tileSize: Int = TILE_SIZE,
    draw: (RenderNode, ColorSpace, (Bitmap) -> Unit) -> Unit = ::drawOnGpu,
) {
    if (document.keepsColors) return
    val colorSpace = checkNotNull(bitmap.colorSpace)
    val colors = ColorShader()
    val target = Canvas(bitmap)
    val replace = Paint().apply { blendMode = BlendMode.SRC }
    for (top in 0 until bitmap.height step tileSize) {
        for (left in 0 until bitmap.width step tileSize) {
            val width = min(tileSize, bitmap.width - left)
            val height = min(tileSize, bitmap.height - top)
            val tile =
                createBitmap(width, height, Bitmap.Config.ARGB_8888, bitmap.hasAlpha(), colorSpace)
            Canvas(tile).drawBitmap(bitmap, -left.toFloat(), -top.toFloat(), replace)
            val image = BitmapShader(tile, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            image.filterMode = BitmapShader.FILTER_MODE_NEAREST
            val node = RenderNode("tile").apply { setPosition(0, 0, width, height) }
            node.beginRecording().drawPaint(
                Paint().apply {
                    shader = colors.update(image, document)
                    blendMode = BlendMode.SRC
                },
            )
            node.endRecording()
            draw(node, colorSpace) {
                target.drawBitmap(it, left.toFloat(), top.toFloat(), replace)
            }
            node.discardDisplayList()
            tile.recycle()
        }
    }
}

private fun drawOnGpu(node: RenderNode, colorSpace: ColorSpace, use: (Bitmap) -> Unit) =
    if (Build.VERSION.SDK_INT >= 34) {
        drawWithBufferRenderer(node, colorSpace, use)
    } else {
        drawWithImageReader(node, colorSpace, use)
    }

@RequiresApi(34)
internal fun drawWithBufferRenderer(
    node: RenderNode,
    colorSpace: ColorSpace,
    use: (Bitmap) -> Unit,
) = HardwareBuffer.create(node.width, node.height, HardwareBuffer.RGBA_8888, 1, USAGE)
    .use { buffer ->
        HardwareBufferRenderer(buffer).use { renderer ->
            renderer.setContentRoot(node)
            val result = CompletableFuture<HardwareBufferRenderer.RenderResult>()
            renderer.obtainRenderRequest()
                .setColorSpace(colorSpace)
                .draw(Runnable::run, result::complete)
            val finished = try {
                result.get(TIMEOUT.seconds, TimeUnit.SECONDS)
            } catch (error: TimeoutException) {
                throw IOException("The GPU did not respond", error)
            } catch (error: ExecutionException) {
                throw IOException("The GPU failed", error)
            }
            if (finished.status != HardwareBufferRenderer.RenderResult.SUCCESS) {
                throw IOException("The GPU failed with status ${finished.status}")
            }
            finished.fence.use(::awaitFence)
            read(buffer, colorSpace, use)
        }
    }

/** For Android 13. Only draws in sRGB. */
internal fun drawWithImageReader(
    node: RenderNode,
    colorSpace: ColorSpace,
    use: (Bitmap) -> Unit,
) = ImageReader.newInstance(node.width, node.height, PixelFormat.RGBA_8888, 1, USAGE)
    .use { reader ->
        val renderer = HardwareRenderer()
        try {
            renderer.isOpaque = false
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            val status = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            val image = reader.acquireNextImage()
                ?: throw IOException("The GPU failed with status $status")
            image.use {
                it.fence.use(::awaitFence)
                checkNotNull(it.hardwareBuffer).use { buffer -> read(buffer, colorSpace, use) }
            }
        } finally {
            renderer.destroy()
        }
    }

private fun awaitFence(fence: SyncFence) {
    if (fence.isValid && !fence.await(TIMEOUT)) throw IOException("The GPU did not respond")
}

private fun read(buffer: HardwareBuffer, colorSpace: ColorSpace, use: (Bitmap) -> Unit) {
    val onGpu = checkNotNull(Bitmap.wrapHardwareBuffer(buffer, colorSpace))
    val readable = onGpu.copy(Bitmap.Config.ARGB_8888, false)
        ?: throw IOException("Can't read the image back from the GPU")
    use(readable)
    readable.recycle()
    onGpu.recycle()
}

/** Every GPU that Android 13 runs on can handle this size. */
internal const val TILE_SIZE = 2048
private const val USAGE =
    HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE
private val TIMEOUT = Duration.ofSeconds(10)
