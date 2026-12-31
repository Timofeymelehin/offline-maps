package com.offlinemaps.phone.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.offlinemaps.phone.places.PlaceCategoryMapper
import com.offlinemaps.phone.places.PlaceFilterGroup
import org.maplibre.android.maps.Style
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates crisp, high-DPI category marker bitmaps (Yandex/Google Maps style) directly
 * onto an Android [Canvas] so markers work 100% offline with zero external sprite assets.
 */
object PoiMarkerBitmaps {
    const val ICON_FOOD = "poi_pin_food"
    const val ICON_SHOP = "poi_pin_shop"
    const val ICON_HEALTH = "poi_pin_health"
    const val ICON_FUEL = "poi_pin_fuel"
    const val ICON_PARK = "poi_pin_park"
    const val ICON_TRANSPORT = "poi_pin_transport"
    const val ICON_BANK = "poi_pin_bank"
    const val ICON_HOTEL = "poi_pin_hotel"
    const val ICON_OTHER = "poi_pin_other"
    const val ICON_SAVED = "poi_pin_saved"
    const val ICON_CAMERA = "poi_pin_camera"
    const val ICON_SELECTED = "poi_pin_selected"

    fun iconIdForPlace(
        categoryKey: String,
        filterGroup: PlaceFilterGroup,
        isSaved: Boolean
    ): String {
        if (isSaved) return ICON_SAVED
        val byKey = PlaceCategoryMapper.iconId(categoryKey, isSaved = false)
        if (byKey != ICON_OTHER) return byKey
        return when (filterGroup) {
            PlaceFilterGroup.FOOD -> ICON_FOOD
            PlaceFilterGroup.SHOP -> ICON_SHOP
            PlaceFilterGroup.HEALTH -> ICON_HEALTH
            PlaceFilterGroup.FUEL -> ICON_FUEL
            PlaceFilterGroup.PARK -> ICON_PARK
            PlaceFilterGroup.TRANSPORT -> ICON_TRANSPORT
            PlaceFilterGroup.SAVED -> ICON_SAVED
            PlaceFilterGroup.ALL -> ICON_OTHER
        }
    }

    fun registerAll(style: Style, density: Float) {
        val d = density.coerceIn(1.5f, 4f)
        val specs = listOf(
            ICON_FOOD to "#FF6D00",
            ICON_SHOP to "#7B1FA2",
            ICON_HEALTH to "#00897B",
            ICON_FUEL to "#1976D2",
            ICON_PARK to "#2E7D32",
            ICON_TRANSPORT to "#0277BD",
            ICON_BANK to "#3949AB",
            ICON_HOTEL to "#512DA8",
            ICON_OTHER to "#455A64",
            ICON_SAVED to "#FFA000",
            ICON_CAMERA to "#D50000"
        )
        for ((id, colorHex) in specs) {
            if (style.getImage(id) == null) {
                style.addImage(id, createCategoryCirclePin(id, Color.parseColor(colorHex), d))
            }
        }
        if (style.getImage(ICON_SELECTED) == null) {
            style.addImage(ICON_SELECTED, createSelectedDropPin(d))
        }
    }

    private fun createCategoryCirclePin(id: String, bgColor: Int, d: Float): Bitmap {
        val sizePx = (28f * d).toInt().coerceAtLeast(48)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val radius = sizePx * 0.39f

        // Soft drop shadow
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy + d * 1.1f, radius + d * 0.8f, shadowPaint)

        // White outer border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, radius + d * 1.6f, borderPaint)

        // Colored badge fill
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, radius, fillPaint)

        // Crisp white pictogram
        val fgFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val fgStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = radius * 0.16f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        val r = radius * 0.52f
        when (id) {
            ICON_FOOD -> drawForkSpoon(canvas, cx, cy, r, fgFill, fgStroke)
            ICON_SHOP -> drawShoppingBag(canvas, cx, cy, r, fgFill, fgStroke)
            ICON_HEALTH -> drawMedicalCross(canvas, cx, cy, r, fgFill)
            ICON_FUEL -> drawFuelPump(canvas, cx, cy, r, fgFill, fgStroke)
            ICON_PARK -> drawTree(canvas, cx, cy, r, fgFill)
            ICON_TRANSPORT -> drawBus(canvas, cx, cy, r, bgColor, fgFill, fgStroke)
            ICON_BANK -> drawCenteredLetter(canvas, cx, cy, radius, "₽", fgFill)
            ICON_HOTEL -> drawCenteredLetter(canvas, cx, cy, radius, "H", fgFill)
            ICON_SAVED -> drawStar(canvas, cx, cy, r * 1.08f, fgFill)
            ICON_CAMERA -> drawCamera(canvas, cx, cy, r, bgColor, fgFill)
            else -> canvas.drawCircle(cx, cy, r * 0.48f, fgFill)
        }
        return bitmap
    }

    private fun createSelectedDropPin(d: Float): Bitmap {
        val width = (36f * d).toInt().coerceAtLeast(64)
        val height = (46f * d).toInt().coerceAtLeast(82)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val cx = width / 2f
        val headCy = width * 0.48f
        val headR = width * 0.36f
        val tipY = height - d * 2f

        // Ground shadow ellipse
        val groundShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(75, 0, 0, 0)
            style = Paint.Style.FILL
        }
        canvas.drawOval(
            RectF(cx - headR * 0.55f, tipY - d * 2.2f, cx + headR * 0.55f, tipY + d * 1.2f),
            groundShadow
        )

        val pinPath = Path().apply {
            moveTo(cx, tipY)
            cubicTo(
                cx - headR * 0.45f, tipY - headR * 0.65f,
                cx - headR, headCy + headR * 0.55f,
                cx - headR, headCy
            )
            arcTo(RectF(cx - headR, headCy - headR, cx + headR, headCy + headR), 180f, 180f, false)
            cubicTo(
                cx + headR, headCy + headR * 0.55f,
                cx + headR * 0.45f, tipY - headR * 0.65f,
                cx, tipY
            )
            close()
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E53935")
            style = Paint.Style.FILL
        }
        val whiteStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = d * 2.2f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(pinPath, fillPaint)
        canvas.drawPath(pinPath, whiteStroke)

        val innerCircle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, headCy, headR * 0.40f, innerCircle)
        return bitmap
    }

    private fun drawForkSpoon(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        fill: Paint,
        stroke: Paint
    ) {
        // Fork (left)
        val fx = cx - r * 0.42f
        canvas.drawLine(fx, cy - r * 0.1f, fx, cy + r * 0.85f, stroke)
        canvas.drawLine(fx - r * 0.22f, cy - r * 0.85f, fx - r * 0.22f, cy - r * 0.2f, stroke)
        canvas.drawLine(fx, cy - r * 0.85f, fx, cy - r * 0.15f, stroke)
        canvas.drawLine(fx + r * 0.22f, cy - r * 0.85f, fx + r * 0.22f, cy - r * 0.2f, stroke)
        canvas.drawLine(fx - r * 0.22f, cy - r * 0.2f, fx + r * 0.22f, cy - r * 0.2f, stroke)
        // Spoon (right)
        val sx = cx + r * 0.42f
        canvas.drawOval(
            RectF(sx - r * 0.28f, cy - r * 0.88f, sx + r * 0.28f, cy + r * 0.02f),
            fill
        )
        canvas.drawLine(sx, cy - r * 0.05f, sx, cy + r * 0.85f, stroke)
    }

    private fun drawShoppingBag(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        fill: Paint,
        stroke: Paint
    ) {
        val body = RectF(cx - r * 0.72f, cy - r * 0.30f, cx + r * 0.72f, cy + r * 0.82f)
        canvas.drawRoundRect(body, r * 0.16f, r * 0.16f, fill)
        val handle = RectF(cx - r * 0.36f, cy - r * 0.86f, cx + r * 0.36f, cy - r * 0.10f)
        canvas.drawArc(handle, 180f, 180f, false, stroke)
    }

    private fun drawMedicalCross(canvas: Canvas, cx: Float, cy: Float, r: Float, fill: Paint) {
        val arm = r * 0.34f
        canvas.drawRoundRect(RectF(cx - arm, cy - r * 0.86f, cx + arm, cy + r * 0.86f), arm * 0.3f, arm * 0.3f, fill)
        canvas.drawRoundRect(RectF(cx - r * 0.86f, cy - arm, cx + r * 0.86f, cy + arm), arm * 0.3f, arm * 0.3f, fill)
    }

    private fun drawFuelPump(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        fill: Paint,
        stroke: Paint
    ) {
        val body = RectF(cx - r * 0.62f, cy - r * 0.82f, cx + r * 0.32f, cy + r * 0.84f)
        canvas.drawRoundRect(body, r * 0.16f, r * 0.16f, fill)
        // Hose on right
        val hose = Path().apply {
            moveTo(cx + r * 0.32f, cy - r * 0.35f)
            lineTo(cx + r * 0.68f, cy - r * 0.1f)
            lineTo(cx + r * 0.68f, cy + r * 0.62f)
            lineTo(cx + r * 0.32f, cy + r * 0.62f)
        }
        canvas.drawPath(hose, stroke)
    }

    private fun drawTree(canvas: Canvas, cx: Float, cy: Float, r: Float, fill: Paint) {
        canvas.drawCircle(cx, cy - r * 0.25f, r * 0.56f, fill)
        canvas.drawCircle(cx - r * 0.36f, cy + r * 0.05f, r * 0.40f, fill)
        canvas.drawCircle(cx + r * 0.36f, cy + r * 0.05f, r * 0.40f, fill)
        canvas.drawRect(RectF(cx - r * 0.14f, cy + r * 0.28f, cx + r * 0.14f, cy + r * 0.88f), fill)
    }

    private fun drawBus(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        bgColor: Int,
        fill: Paint,
        stroke: Paint
    ) {
        val body = RectF(cx - r * 0.66f, cy - r * 0.78f, cx + r * 0.66f, cy + r * 0.56f)
        canvas.drawRoundRect(body, r * 0.22f, r * 0.22f, fill)
        // Windshield cutout
        val windowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(
            RectF(cx - r * 0.46f, cy - r * 0.54f, cx + r * 0.46f, cy - r * 0.02f),
            r * 0.10f,
            r * 0.10f,
            windowPaint
        )
        // Wheels
        canvas.drawLine(cx - r * 0.40f, cy + r * 0.58f, cx - r * 0.40f, cy + r * 0.82f, stroke)
        canvas.drawLine(cx + r * 0.40f, cy + r * 0.58f, cx + r * 0.40f, cy + r * 0.82f, stroke)
    }

    private fun drawCenteredLetter(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        text: String,
        fill: Paint
    ) {
        val textPaint = Paint(fill).apply {
            textSize = radius * 1.18f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, cx, baseline, textPaint)
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, outerR: Float, fill: Paint) {
        val innerR = outerR * 0.44f
        val path = Path()
        for (i in 0 until 10) {
            val angle = Math.toRadians((-90 + i * 36).toDouble())
            val rad = if (i % 2 == 0) outerR else innerR
            val x = cx + (rad * cos(angle)).toFloat()
            val y = cy + (rad * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, fill)
    }

    private fun drawCamera(canvas: Canvas, cx: Float, cy: Float, r: Float, bgColor: Int, fill: Paint) {
        // Camera body
        canvas.drawRoundRect(
            RectF(cx - r * 0.80f, cy - r * 0.46f, cx + r * 0.80f, cy + r * 0.62f),
            r * 0.18f,
            r * 0.18f,
            fill
        )
        // Top viewfinder hump
        canvas.drawRoundRect(
            RectF(cx - r * 0.36f, cy - r * 0.72f, cx + r * 0.36f, cy - r * 0.36f),
            r * 0.12f,
            r * 0.12f,
            fill
        )
        // Lens cutout
        val lensCutout = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy + r * 0.08f, r * 0.28f, lensCutout)
        canvas.drawCircle(cx, cy + r * 0.08f, r * 0.13f, fill)
    }
}
