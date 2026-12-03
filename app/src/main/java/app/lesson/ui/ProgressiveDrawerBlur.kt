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
    private val distortion: Float,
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

    fun effect(covered: Float, shift: Float, featherWidth: Float, strength: Float): RenderEffect {
        setGeometry(vertical, covered, shift, featherWidth, strength)
        setGeometry(horizontal, covered, shift, featherWidth, strength)
        val verticalPass = android.graphics.RenderEffect.createChainEffect(
            android.graphics.RenderEffect.createRuntimeShaderEffect(vertical, "scene"),
            prefilter,
        )
        val gaussianBlur = android.graphics.RenderEffect.createChainEffect(
            android.graphics.RenderEffect.createRuntimeShaderEffect(horizontal, "scene"),
            verticalPass,
        )
        return android.graphics.RenderEffect.createChainEffect(
            gaussianBlur,
            android.graphics.RenderEffect.createBlurEffect(
                4.0f * strength,
                2.6f * strength,
                android.graphics.Shader.TileMode.CLAMP,
            ),
        ).asComposeRenderEffect()
    }

    private fun setGeometry(shader: RuntimeShader, covered: Float, shift: Float, featherWidth: Float, strength: Float) {
        shader.setFloatUniform("geometry", covered, shift, if (rtl) -1f else 1f, transitionWidth)
        shader.setFloatUniform("radii", strongRadius, edgeRadius)
        shader.setFloatUniform("featherWidth", featherWidth)
        shader.setFloatUniform("strength", strength)
        shader.setFloatUniform("distortion", distortion)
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
uniform float strength;
uniform float distortion;

half4 sampleScene(float2 pos) {
    // Stay inside the downsampled layer's antialiased boundary. Sampling the
    // outermost half-pixel can reintroduce the sharp scene through its alpha.
    float2 guard = min(float2(2.0), texSize * 0.5);
    return scene.eval(clamp(pos, guard, texSize - guard));
}

half4 main(float2 pos) {
    float screenX = pos.x + geometry.y;
    float leadingX = geometry.z > 0.0 ? screenX : texSize.x - screenX;
    float distance = leadingX - geometry.x;
    float exposedDistance = max(distance, 0.0);
    float inner = 1.0 - smoothstep(-geometry.w, 0.0, distance);
    // Move and narrow the feather while retaining a constant blur under the drawer.
    float exposed = clamp(distance / max(0.001, featherWidth), 0.0, 1.0);
    float edgeAmount = 1.0 - smoothstep(0.0, 1.0, exposed);
    float radius = mix(radii.y, radii.x, inner) * strength * edgeAmount;
    float2 spacing = axis * (max(radius, 0.05) / 8.0);
    float refractShape = exp(-exposedDistance / max(featherWidth * 0.72, 1.0));
    float displacement = distortion * strength * edgeAmount * refractShape * maskOutput;
    float2 samplePos = pos + float2(geometry.z * displacement, 0.0);

    half4 color = sampleScene(samplePos);
    float total = 1.0;
    for (int i = 1; i <= 8; ++i) {
        float offset = float(i);
        float weight = exp(-offset * offset * 0.0581095);
        float2 delta = offset * spacing;
        color += (sampleScene(samplePos + delta) + sampleScene(samplePos - delta)) * half(weight);
        total += 2.0 * weight;
    }
    half4 filtered = color / half(total);
    if (maskOutput > 0.5 && filtered.a > 0.001) {
        // The filtered scene replaces the original within the feather mask.
        // Restore coverage lost while sampling the edges of the render layer.
        return half4(filtered.rgb / filtered.a, 1.0);
    }
    return filtered;
}
"""
