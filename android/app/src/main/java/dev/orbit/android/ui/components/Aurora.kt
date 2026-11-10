package dev.orbit.android.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.orbit.android.ui.theme.AuroraPalette
import dev.orbit.android.ui.theme.LocalAurora
import kotlin.math.cos
import kotlin.math.sin

// Soft pastel mesh: each blob mixes the near-white base toward a pastel tint.
private const val MESH_SKSL = """
uniform float2 res;
uniform float t;
uniform half4 c1;
uniform half4 c2;
uniform half4 c3;
uniform half4 c4;
uniform half4 bg;

half4 main(float2 fc) {
    float2 p = (fc - 0.5 * res) / res.y;
    float2 q = p + 0.06 * float2(sin(p.y * 2.3 + t * 0.25), cos(p.x * 2.1 - t * 0.21));
    float3 col = float3(bg.rgb);
    float2 b1 = float2(0.45 * sin(t * 0.07) - 0.15, -0.42 + 0.10 * cos(t * 0.09));
    float2 b2 = float2(0.40 * cos(t * 0.05 + 1.7) + 0.25, 0.05 + 0.20 * sin(t * 0.08 + 0.4));
    float2 b3 = float2(0.35 * sin(t * 0.06 + 3.1) - 0.2, 0.45 + 0.12 * cos(t * 0.07 + 2.2));
    float2 b4 = float2(0.30 * cos(t * 0.04 + 4.0) + 0.3, -0.10 + 0.25 * sin(t * 0.06 + 5.0));
    col = mix(col, float3(c1.rgb), 0.85 * exp(-3.2 * dot(q - b1, q - b1)));
    col = mix(col, float3(c2.rgb), 0.70 * exp(-4.0 * dot(q - b2, q - b2)));
    col = mix(col, float3(c3.rgb), 0.55 * exp(-5.0 * dot(q - b3, q - b3)));
    col = mix(col, float3(c4.rgb), 0.45 * exp(-5.5 * dot(q - b4, q - b4)));
    return half4(half3(col), 1.0);
}
"""

@RequiresApi(33)
private class MeshShader {
    val shader = RuntimeShader(MESH_SKSL)
    val brush = ShaderBrush(shader)
}

private fun RuntimeShader.color(name: String, c: Color) = setFloatUniform(name, c.red, c.green, c.blue, 1f)

/**
 * Light pastel mesh background that drifts very slowly. AGSL RuntimeShader on API 33+, layered
 * radial gradients below. Stops animating while the screen is not resumed.
 */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    val palette = LocalAurora.current
    val time = rememberAnimTime()
    val drawer: DrawScope.() -> Unit = if (Build.VERSION.SDK_INT >= 33) {
        val s = remember { MeshShader() }
        val fn: DrawScope.() -> Unit = {
            s.shader.setFloatUniform("res", size.width, size.height)
            s.shader.setFloatUniform("t", time.value + 10f)
            s.shader.color("c1", palette.a)
            s.shader.color("c2", palette.b)
            s.shader.color("c3", palette.c)
            s.shader.color("c4", palette.d)
            s.shader.color("bg", palette.bg)
            drawRect(s.brush)
        }
        fn
    } else {
        val fn: DrawScope.() -> Unit = { drawFallback(palette, time.value + 10f) }
        fn
    }
    Box(modifier.drawBehind(drawer)) { content() }
}

private fun DrawScope.drawFallback(p: AuroraPalette, t: Float) {
    drawRect(p.bg)
    val w = size.width
    val h = size.height
    fun blob(c: Color, x: Float, y: Float, r: Float, a: Float) {
        val center = Offset(w * 0.5f + x * h, h * 0.5f + y * h)
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = a), Color.Transparent), center, r * h), r * h, center)
    }
    blob(p.a, 0.45f * sin(t * 0.07f) - 0.15f, -0.42f, 0.55f, 0.9f)
    blob(p.b, 0.40f * cos(t * 0.05f + 1.7f) + 0.25f, 0.05f, 0.45f, 0.75f)
    blob(p.c, 0.35f * sin(t * 0.06f + 3.1f) - 0.2f, 0.45f, 0.4f, 0.6f)
    blob(p.d, 0.30f * cos(t * 0.04f + 4.0f) + 0.3f, -0.1f, 0.38f, 0.5f)
}
