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
    private val prefilterRadius: Float,
) {
    private val horizontal = RuntimeShader(ProgressiveDrawerShader).apply {
        setFloatUniform("texSize", width, height)
        setFloatUniform("axis", 1f, 0f)
        setFloatUniform("maskOutput", 1f)
        setColorUniform("graphite", android.graphics.Color.rgb(40, 42, 47))
    }
    private val vertical = RuntimeShader(ProgressiveDrawerShader).apply {
        setFloatUniform("texSize", width, height)
        setFloatUniform("axis", 0f, 1f)
        setFloatUniform("maskOutput", 0f)
        setColorUniform("graphite", android.graphics.Color.rgb(40, 42, 47))
    }

    fun effect(covered: Float, shift: Float, featherWidth: Float, strength: Float): RenderEffect {
        setGeometry(vertical, covered, shift, featherWidth, strength)
        setGeometry(horizontal, covered, shift, featherWidth, strength)
        val smoothing = (prefilterRadius * strength).coerceAtLeast(.001f)
        val prefilter = android.graphics.RenderEffect.createBlurEffect(
            smoothing, smoothing, android.graphics.Shader.TileMode.CLAMP,
        )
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
                (1.8f * strength).coerceAtLeast(.001f),
                (1.0f * strength).coerceAtLeast(.001f),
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
layout(color) uniform half4 graphite;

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
    float inner = 1.0 - smoothstep(-geometry.w, 0.0, distance);
    // Move and narrow the feather while retaining a constant blur under the drawer.
    float exposed = clamp(distance / max(0.001, featherWidth), 0.0, 1.0);
    float edgeAmount = 1.0 - smoothstep(0.0, 1.0, exposed);
    // Fade detail across the viewport as well as across the moving drawer edge.
    float screenFraction = clamp(leadingX / max(texSize.x, 1.0), 0.0, 1.0);
    float spatialStrength = mix(1.0, 0.38, smoothstep(0.04, 1.0, screenFraction));
    // The rim follows the drawer, with a broad shoulder outside and a tighter one inside.
    float shoulder = geometry.w * (distance < 0.0 ? 0.62 : 0.95);
    float edgePosition = distance / max(shoulder, 1.0);
    float nearEdge = exp(-edgePosition * edgePosition);
    float baseRadius = mix(radii.y, radii.x, inner) * spatialStrength;
    float radius = (baseRadius + radii.y * 0.42 * nearEdge) * strength * edgeAmount;

    // Curved offset across the height bends lines locally as the drawer passes over them.
    float y = clamp(pos.y / max(texSize.y, 1.0), 0.0, 1.0);
    float centeredY = 2.0 * y - 1.0;
    float arch = 1.0 - centeredY * centeredY;
    float deform = strength * nearEdge * edgeAmount * maskOutput;
    float2 displacement = distortion * deform * float2(
        geometry.z * (0.23 + 0.77 * arch),
        -centeredY * arch * 1.05
    );
    float spread = 1.0 + nearEdge * strength * (0.13 + 0.31 * maskOutput);
    float2 spacing = axis * (max(radius, 0.05) / 8.0) * spread;
    float2 samplePos = pos + displacement;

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
        half tint = half(strength * edgeAmount * (0.105 + 0.47 * nearEdge));
        half3 frosted = mix(filtered.rgb / filtered.a, graphite.rgb, tint);
        return half4(frosted, 1.0);
    }
    return filtered;
}
"""
