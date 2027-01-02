package com.watamote.plato

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.watamote.plato.core.Chess
import kotlin.math.abs

/** Small drawings of the chess pieces, to go with their names: it is easy to take a queen for a king. */
class PieceIcon {
    private val inside = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.05f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    /** @param piece its kind, negative for a black one, as on a [com.watamote.plato.core.ChessBoard] */
    fun draw(canvas: Canvas, piece: Int, x: Float, y: Float, size: Float) {
        val (shape, lines) = SHAPES[abs(piece) - 1]
        canvas.save()
        canvas.translate(x - size / 2, y - size / 2)
        canvas.scale(size, size)
        inside.color = if (piece > 0) Color.rgb(245, 245, 245) else Color.rgb(58, 58, 66)
        // Around a black one, a dark edge would not show on the dark panel.
        edge.color = if (piece > 0) Color.rgb(95, 95, 100) else Color.rgb(230, 230, 235)
        canvas.drawPath(shape, edge)
        canvas.drawPath(shape, inside)
        edge.strokeWidth = 0.035f
        canvas.drawPath(lines, edge)
        edge.strokeWidth = 0.05f
        canvas.restore()
    }

    private companion object {
        /** In a square of side 1: the outline of each piece from the pawn to the king, then the lines on it. */
        val SHAPES: List<Pair<Path, Path>> by lazy { listOf(pawn(), knight(), bishop(), rook(), queen(), king()) }

        fun polygon(vararg points: Float) = Path().apply {
            moveTo(points[0], points[1])
            for (i in 2 until points.size step 2) lineTo(points[i], points[i + 1])
            close()
        }

        fun Path.add(other: Path) = apply { op(other, Path.Op.UNION) }
        fun disk(x: Float, y: Float, r: Float) = Path().apply { addCircle(x, y, r, Path.Direction.CW) }
        fun bar(x0: Float, y0: Float, x1: Float, y1: Float, r: Float = 0.03f) =
            Path().apply { addRoundRect(RectF(x0, y0, x1, y1), r, r, Path.Direction.CW) }

        /** What all of them stand on. */
        fun foot(half: Float) = bar(0.5f - half, 0.84f, 0.5f + half, 0.96f).add(bar(0.56f - half, 0.74f, 0.44f + half, 0.86f))
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) = Path().apply {
            moveTo(x0, y0)
            lineTo(x1, y1)
        }

        fun pawn() = foot(0.27f).add(polygon(0.45f, 0.4f, 0.55f, 0.4f, 0.65f, 0.78f, 0.35f, 0.78f)).add(bar(0.37f, 0.38f, 0.63f, 0.46f))
            .add(disk(0.5f, 0.25f, 0.145f)) to line(0.34f, 0.845f, 0.66f, 0.845f)

        fun knight() = foot(0.31f).add(Path().apply {
            moveTo(0.3f, 0.78f)
            cubicTo(0.31f, 0.62f, 0.5f, 0.57f, 0.48f, 0.43f)
            lineTo(0.3f, 0.55f)
            quadTo(0.17f, 0.57f, 0.15f, 0.46f)
            lineTo(0.32f, 0.23f)
            lineTo(0.35f, 0.06f)
            lineTo(0.47f, 0.15f)
            cubicTo(0.78f, 0.2f, 0.8f, 0.5f, 0.72f, 0.78f)
            close()
        }) to line(0.31f, 0.845f, 0.69f, 0.845f).apply { addCircle(0.4f, 0.29f, 0.012f, Path.Direction.CW) }

        fun bishop() = foot(0.28f).add(Path().apply {
            moveTo(0.5f, 0.12f)
            cubicTo(0.84f, 0.38f, 0.7f, 0.56f, 0.62f, 0.64f)
            lineTo(0.66f, 0.78f)
            lineTo(0.34f, 0.78f)
            lineTo(0.38f, 0.64f)
            cubicTo(0.3f, 0.56f, 0.16f, 0.38f, 0.5f, 0.12f)
            close()
        }).add(disk(0.5f, 0.1f, 0.06f)) to line(0.33f, 0.845f, 0.67f, 0.845f).apply {
            moveTo(0.52f, 0.42f)
            lineTo(0.63f, 0.28f)
        }

        fun rook() = foot(0.3f).add(polygon(
            0.25f, 0.1f, 0.37f, 0.1f, 0.37f, 0.18f, 0.44f, 0.18f, 0.44f, 0.1f, 0.56f, 0.1f, 0.56f, 0.18f, 0.63f, 0.18f, 0.63f, 0.1f, 0.75f, 0.1f,
            0.75f, 0.28f, 0.65f, 0.36f, 0.68f, 0.78f, 0.32f, 0.78f, 0.35f, 0.36f, 0.25f, 0.28f
        )) to line(0.33f, 0.845f, 0.67f, 0.845f).apply {
            moveTo(0.35f, 0.36f)
            lineTo(0.65f, 0.36f)
        }

        /** An open crown: four points, with a ball on each. */
        fun queen() = foot(0.32f).add(polygon(
            0.28f, 0.78f, 0.1f, 0.26f, 0.29f, 0.5f, 0.36f, 0.14f, 0.5f, 0.48f, 0.64f, 0.14f, 0.71f, 0.5f, 0.9f, 0.26f, 0.72f, 0.78f
        )).add(disk(0.1f, 0.26f, 0.075f)).add(disk(0.36f, 0.13f, 0.075f)).add(disk(0.64f, 0.13f, 0.075f)).add(disk(0.9f, 0.26f, 0.075f)) to
            line(0.3f, 0.845f, 0.7f, 0.845f)

        /** A closed crown, with a cross on it. */
        fun king() = foot(0.32f).add(Path().apply {
            moveTo(0.29f, 0.78f)
            cubicTo(-0.04f, 0.5f, 0.08f, 0.24f, 0.28f, 0.24f)
            cubicTo(0.38f, 0.24f, 0.45f, 0.28f, 0.5f, 0.34f)
            cubicTo(0.55f, 0.28f, 0.62f, 0.24f, 0.72f, 0.24f)
            cubicTo(0.92f, 0.24f, 1.04f, 0.5f, 0.71f, 0.78f)
            close()
        }).add(bar(0.455f, 0.02f, 0.545f, 0.4f, 0.01f)).add(bar(0.38f, 0.08f, 0.62f, 0.165f, 0.01f)).apply {
            for (side in listOf(-1f, 1f)) op(Path().apply {
                moveTo(0.5f + side * 0.07f, 0.64f)
                lineTo(0.5f + side * 0.07f, 0.42f)
                cubicTo(0.5f + side * 0.2f, 0.3f, 0.5f + side * 0.42f, 0.42f, 0.5f + side * 0.2f, 0.64f)
                close()
            }, Path.Op.DIFFERENCE)
        } to line(0.3f, 0.845f, 0.7f, 0.845f)

        init {
            check(Chess.PAWN == 1 && Chess.KING == 6)
        }
    }
}
