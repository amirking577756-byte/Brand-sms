package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BrandViolet
import com.example.ui.theme.BrandVioletLight

@Composable
fun BrandSupportLogo(
    size: Dp = 44.dp,
    contentDescription: String? = null,
    modifier: Modifier = Modifier
) {
    val semanticsModifier = if (contentDescription != null) {
        modifier.semantics { this.contentDescription = contentDescription }
    } else {
        modifier
    }

    Canvas(modifier = semanticsModifier.size(size)) {
        val w = this.size.width
        val h = this.size.height

        // Circular violet gradient background
        drawCircle(
            brush = Brush.linearGradient(
                colors = listOf(BrandViolet, BrandVioletLight),
                start = Offset.Zero,
                end = Offset(w, h)
            ),
            radius = w / 2f
        )

        // White chat bubble silhouette inside
        val bubbleLeft = w * 0.24f
        val bubbleTop = h * 0.25f
        val bubbleRight = w * 0.76f
        val bubbleBottom = h * 0.69f
        val corner = w * 0.10f

        drawRoundRect(
            color = Color.White,
            topLeft = Offset(bubbleLeft, bubbleTop),
            size = Size(bubbleRight - bubbleLeft, bubbleBottom - bubbleTop),
            cornerRadius = CornerRadius(corner, corner)
        )

        val tailPath = Path().apply {
            moveTo(w * 0.34f, bubbleBottom - 1f)
            lineTo(w * 0.29f, h * 0.79f)
            lineTo(w * 0.46f, bubbleBottom - 1f)
            close()
        }
        drawPath(path = tailPath, color = Color.White, style = Fill)

        // Stylized bold "S" path scaled from 108x108 icon coordinates
        val sx = w / 108f
        val sy = h / 108f
        val sPath = Path().apply {
            moveTo(54.3f * sx, 62.5f * sy)
            cubicTo(48.4f * sx, 62.5f * sy, 44.3f * sx, 59.7f * sy, 43.9f * sx, 55.4f * sy)
            lineTo(49.1f * sx, 54.8f * sy)
            cubicTo(49.4f * sx, 57.0f * sy, 51.3f * sx, 58.2f * sy, 54.4f * sx, 58.2f * sy)
            cubicTo(57.2f * sx, 58.2f * sy, 58.9f * sx, 57.0f * sy, 58.9f * sx, 55.3f * sy)
            cubicTo(58.9f * sx, 53.7f * sy, 57.6f * sx, 52.8f * sy, 54.8f * sx, 52.2f * sy)
            lineTo(52.0f * sx, 51.6f * sy)
            cubicTo(46.8f * sx, 50.5f * sy, 44.6f * sx, 48.1f * sy, 44.6f * sx, 44.5f * sy)
            cubicTo(44.6f * sx, 40.2f * sy, 48.4f * sx, 37.4f * sy, 53.9f * sx, 37.4f * sy)
            cubicTo(59.4f * sx, 37.4f * sy, 63.1f * sx, 40.0f * sy, 63.5f * sx, 44.1f * sy)
            lineTo(58.4f * sx, 44.7f * sy)
            cubicTo(58.1f * sx, 42.7f * sy, 56.4f * sx, 41.6f * sy, 53.8f * sx, 41.6f * sy)
            cubicTo(51.2f * sx, 41.6f * sy, 49.7f * sx, 42.7f * sy, 49.7f * sx, 44.3f * sy)
            cubicTo(49.7f * sx, 45.8f * sy, 50.9f * sx, 46.6f * sy, 53.6f * sx, 47.2f * sy)
            lineTo(56.4f * sx, 47.8f * sy)
            cubicTo(61.8f * sx, 48.9f * sy, 64.1f * sx, 51.2f * sy, 64.1f * sx, 55.0f * sy)
            cubicTo(64.1f * sx, 59.6f * sy, 60.2f * sx, 62.5f * sy, 54.3f * sx, 62.5f * sy)
            close()
        }
        drawPath(path = sPath, color = BrandViolet, style = Fill)
    }
}
