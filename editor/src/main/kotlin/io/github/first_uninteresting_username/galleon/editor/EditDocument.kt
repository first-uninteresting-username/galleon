package io.github.first_uninteresting_username.galleon.editor

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/** Everything done to an image, without its pixels. Positions are relative to the original. */
@Serializable
data class EditDocument(
    val version: Int = CURRENT_VERSION,
    val geometry: Geometry = Geometry(),
    val adjustments: Adjustments = Adjustments(),
    val filter: AppliedFilter? = null,
    /** From bottom to top, except that hidden areas are always below all others. */
    val marks: List<Mark> = emptyList(),
) {
    /** The same crop with untouched colors. */
    internal fun withoutColors() = copy(adjustments = Adjustments(), filter = null)

    companion object {
        const val CURRENT_VERSION = 1
    }
}

/**
 * A crop box laid over the upright original, and how its contents are turned afterwards.
 *
 * The box is tilted against the image by [angle], so its contents come out straight. It always
 * lies fully inside the image.
 */
@Serializable
data class Geometry(
    /** The middle of the box, as fractions of the image's width and height. */
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    /** The lengths of the box's own sides, as fractions of the image's width and height. */
    val width: Float = 1f,
    val height: Float = 1f,
    /** How far the image is turned clockwise to straighten it, in degrees. */
    val angle: Float = 0f,
    /** Mirrored left to right, after straightening. */
    val flipped: Boolean = false,
    /** Clockwise quarter turns, from 0 to 3, after flipping. */
    val quarterTurns: Int = 0,
) {
    internal val isSideways get() = quarterTurns % 2 != 0

    fun rotatedLeft() = copy(quarterTurns = (quarterTurns + 3) % 4)

    /** Mirrors what is visible left to right, whichever way it is turned. */
    fun mirrored() = copy(flipped = !flipped, quarterTurns = (4 - quarterTurns) % 4)
}

/** The steps of one editing session. */
@Serializable(with = EditHistorySerializer::class)
data class EditHistory(val steps: List<EditDocument>, val position: Int = steps.lastIndex) {
    constructor(start: EditDocument) : this(listOf(start))

    val current get() = steps[position]
    val canUndo get() = position > 0
    val canRedo get() = position < steps.lastIndex

    fun undo() = if (canUndo) copy(position = position - 1) else this

    fun redo() = if (canRedo) copy(position = position + 1) else this

    /** Adds a step and drops those that were undone. */
    fun add(document: EditDocument): EditHistory {
        if (document == current) return this
        return EditHistory((steps.take(position + 1) + document).takeLast(MAX_STEPS))
    }
}

private const val MAX_STEPS = 100

/** Stores each mark once, because most stay the same from step to step. */
@Serializable
private class StoredHistory(
    val marks: List<Mark>,
    val steps: List<StoredStep>,
    val position: Int,
)

@Serializable
private class StoredStep(val withoutMarks: EditDocument, val marks: List<Int>)

internal object EditHistorySerializer : KSerializer<EditHistory> {
    override val descriptor = StoredHistory.serializer().descriptor

    override fun serialize(encoder: Encoder, value: EditHistory) {
        val marks = LinkedHashMap<Mark, Int>()
        val steps = value.steps.map { step ->
            StoredStep(
                step.copy(marks = emptyList()),
                step.marks.map { marks.getOrPut(it) { marks.size } },
            )
        }
        val stored = StoredHistory(marks.keys.toList(), steps, value.position)
        encoder.encodeSerializableValue(StoredHistory.serializer(), stored)
    }

    override fun deserialize(decoder: Decoder): EditHistory {
        val stored = decoder.decodeSerializableValue(StoredHistory.serializer())
        val steps = stored.steps.map { step ->
            step.withoutMarks.copy(marks = step.marks.map(stored.marks::get))
        }
        return EditHistory(steps, stored.position)
    }
}
