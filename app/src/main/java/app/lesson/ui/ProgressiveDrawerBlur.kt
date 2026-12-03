package app.lesson.ui

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect

/** Draw two separable Gaussian passes. The radius comes from the pixel's distance to the drawer edge. */
@RequiresApi(33)
internal class ProgressiveDrawerBlur(
    width: Float,
    height: Float,
    private val rtl: Boolean,
    private val strongRadius: Float,
    private val edgeRadius: Float,
    private val transitionWidth: Float,
    prefilterRadius: Float,
) {
    private val prefilter = android.graphics.RenderEffect.createBlurEffect(
        prefilterRadius, prefilterRadius, android.graphics.Shader.TileMode.CLAMP,
    )
    private val horizontal = RuntimeShader(ProgressiveDrawerShader).apply {
        setFloatUniform("texSize", width, height)
        setFloatUniform("axis", 1f, 0f)
        setFloatUniform("maskOutput", 1f)
    }
    private val vertical = RuntimeShader(ProgressiveDrawerShader).apply {
        setFloatUniform("texSize", width, height)
        setFloatUniform("axis", 0f, 1f)
        setFloatUniform("maskOutput", 0f)
    }

    fun effect(covered: Float, shift: Float, featherWidth: Float): RenderEffect {
        setGeometry(vertical, covered, shift, featherWidth)
        setGeometry(horizontal, covered, shift, featherWidth)
        val verticalPass = android.graphics.RenderEffect.createChainEffect(
            android.graphics.RenderEffect.createRuntimeShaderEffect(vertical, "scene"),
            prefilter,
        )
        return android.graphics.RenderEffect.createChainEffect(
            android.graphics.RenderEffect.createRuntimeShaderEffect(horizontal, "scene"),
            verticalPass,
        ).asComposeRenderEffect()
    }

    private fun setGeometry(shader: RuntimeShader, covered: Float, shift: Float, featherWidth: Float) {
        shader.setFloatUniform("geometry", covered, shift, if (rtl) -1f else 1f, transitionWidth)
        shader.setFloatUniform("radii", strongRadius, edgeRadius)
        shader.setFloatUniform("featherWidth", featherWidth)
    }
}

private const val ProgressiveDrawerShader = """
uniform shader scene;
uniform float2 texSize;
uniform float2 axis;
uniform float4 geometry;
uniform float2 radii;
uniform float maskOutput;
uniform float featherWidth;

half4 sampleScene(float2 pos) {
    return scene.eval(clamp(pos, float2(0.5), texSize - float2(0.5)));
}

half4 main(float2 pos) {
    float screenX = pos.x + geometry.y;
    float leadingX = geometry.z > 0.0 ? screenX : texSize.x - screenX;
    float distance = leadingX - geometry.x;
    float inner = 1.0 - smoothstep(-geometry.w, 0.0, distance);
    // Move and narrow the feather while retaining a constant blur under the drawer.
    float exposed = clamp(distance / max(0.001, featherWidth), 0.0, 1.0);
    // Hold the exposed glass at 85% through the inner section, then ease to clear.
    float fade = 1.0 - 0.15 * smoothstep(0.0, 0.17, exposed)
                     - 0.85 * smoothstep(0.48, 1.0, exposed);
    float radius = mix(radii.y, radii.x, inner) * fade;
    half opacity = half(mix(1.0, fade, maskOutput));
    if (radius < 0.05) {
        return sampleScene(pos) * opacity;
    }

    float2 spacing = axis * (radius / 8.0);
    half4 color = sampleScene(pos);
    float total = 1.0;
    for (int i = 1; i <= 8; ++i) {
        float offset = float(i);
        float weight = exp(-offset * offset * 0.0581095);
        float2 delta = offset * spacing;
        color += (sampleScene(pos + delta) + sampleScene(pos - delta)) * half(weight);
        total += 2.0 * weight;
    }
    return color * (opacity / half(total));
}
"""
