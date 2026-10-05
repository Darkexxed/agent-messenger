package com.example.agentmessenger

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun UiGlyph(kind: String, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val w = size.width; val h = size.height; val stroke = w * 0.08f
        fun line(x: Float, y: Float, xx: Float, yy: Float) = drawLine(color, Offset(w*x,h*y), Offset(w*xx,h*yy), stroke, StrokeCap.Round)
        when(kind) {
            "settings" -> {
                drawCircle(color, w*0.28f, style = Stroke(stroke))
                drawCircle(color, w*0.09f, style = Stroke(stroke))
                for (i in 0..7) {
                    val a = i * Math.PI / 4
                    line(0.5f+cos(a).toFloat()*0.3f, 0.5f+sin(a).toFloat()*0.3f,
                        0.5f+cos(a).toFloat()*0.4f, 0.5f+sin(a).toFloat()*0.4f)
                }
            }
            "back" -> { line(0.6f,0.22f,0.32f,0.5f); line(0.32f,0.5f,0.6f,0.78f) }
            "chevron" -> { line(0.4f,0.22f,0.68f,0.5f); line(0.68f,0.5f,0.4f,0.78f) }
            "add" -> { line(0.5f,0.2f,0.5f,0.8f); line(0.2f,0.5f,0.8f,0.5f) }
            "send" -> { line(0.5f,0.8f,0.5f,0.22f); line(0.24f,0.48f,0.5f,0.22f); line(0.5f,0.22f,0.76f,0.48f) }
        }
    }
}
