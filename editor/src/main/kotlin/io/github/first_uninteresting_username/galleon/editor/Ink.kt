package io.github.first_uninteresting_username.galleon.editor

import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.storage.decode
import androidx.ink.storage.encode
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInputBatch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** The path of a finger or pen, in the coordinates of marks. Shared by all copies of a mark. */
@Serializable(with = InkSerializer::class)
class Ink internal constructor(internal val encoded: String) {
    private val inputs: StrokeInputBatch by lazy {
        StrokeInputBatch.decode(ByteArrayInputStream(Base64.getDecoder().decode(encoded)))
    }

    internal val points: List<Vector> by lazy {
        List(inputs.size) { index -> inputs[index].let { Vector(it.x, it.y) } }
    }

    internal val width by lazy { points.maxOf(Vector::x) - points.minOf(Vector::x) }
    internal val height by lazy { points.maxOf(Vector::y) - points.minOf(Vector::y) }
    internal val center by lazy {
        Vector(
            (points.maxOf(Vector::x) + points.minOf(Vector::x)) / 2,
            (points.maxOf(Vector::y) + points.minOf(Vector::y)) / 2,
        )
    }

    /** The last one made, because its shape takes a while to calculate. */
    private var stroke: Stroke? = null

    @Synchronized
    internal fun strokeWith(brush: Brush): Stroke {
        stroke?.let { if (it.brush == brush) return it }
        return Stroke(brush, inputs).also { stroke = it }
    }

    override fun equals(other: Any?) = other is Ink && other.encoded == encoded

    override fun hashCode() = encoded.hashCode()

    internal companion object {
        fun of(inputs: StrokeInputBatch): Ink {
            val bytes = ByteArrayOutputStream()
            inputs.encode(bytes)
            return Ink(Base64.getEncoder().encodeToString(bytes.toByteArray()))
        }
    }
}

internal object InkSerializer : KSerializer<Ink> {
    override val descriptor = PrimitiveSerialDescriptor("Ink", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Ink) = encoder.encodeString(value.encoded)

    override fun deserialize(decoder: Decoder) = Ink(decoder.decodeString())
}

/** [size] is the width of the line and [color] opaque. */
internal fun brushOf(color: Int, size: Float, isHighlighter: Boolean) = Brush.createWithColorIntArgb(
    family = if (isHighlighter) HIGHLIGHTER else PEN,
    colorIntArgb = if (isHighlighter) color and 0xFFFFFF or HIGHLIGHTER_ALPHA else color,
    size = size.coerceAtLeast(EPSILON),
    epsilon = EPSILON,
)

private val PEN = StockBrushes.marker()
private val HIGHLIGHTER = StockBrushes.highlighter()
private const val HIGHLIGHTER_ALPHA = 0x66 shl 24

/** The smallest detail kept, small enough for an export of 20,000 pixels. */
private const val EPSILON = 0.1f
