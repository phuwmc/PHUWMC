#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.3's own core/text.fsh, with the moving logo and dots of the teleport screen: see text.vsh.

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#endif

layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
#ifdef IS_GUI
layout(location = 4) in vec2 nanoPlace;
layout(location = 5) in float nanoTime;
layout(location = 6) flat in int nanoPiece;
#endif

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    #endif

    #if !defined(IS_SEE_THROUGH) && !defined(IS_GUI)

    #ifdef OIT_ACCUMULATE
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    color = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
    #endif

    return color;
}

#ifdef IS_GUI
/** How much of this pixel a box with round corners covers. one: how big the pixel is. */
float box(vec2 at, vec4 sides, float one) {
    vec2 half_ = 0.5 * sides.zw, d = abs(at - sides.xy - half_) - half_ + min(0.08, half_.y);
    float away = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - min(0.08, half_.y);
    return clamp(0.5 - away / one, 0.0, 1.0);
}

/** A picture with many more pixels than it is drawn with: the average of what lies under this pixel, so it has smooth edges. */
vec4 smoothly() {
    vec2 ux = dFdx(texCoord0), uy = dFdy(texCoord0), px = dFdx(nanoPlace), py = dFdy(nanoPlace);
    vec2 low = nanoPiece == 1 ? vec2(-32.0, -32.4) : vec2(0.002), high = nanoPiece == 1 ? vec2(32.0, 38.4) : vec2(0.998);
    vec4 sum = vec4(0.0);
    for (int i = 0; i < 36; i++) {
        vec2 by = (vec2(i % 6, i / 6) + 0.5) / 6.0 - 0.5;
        vec2 place = nanoPlace + by.x * px + by.y * py;
        if (place == clamp(place, low, high)) {
            vec4 c = textureLod(Sampler0, texCoord0 + by.x * ux + by.y * uy, 0.0);
            sum += vec4(c.rgb * c.a, c.a);
        }
    }
    return sum.a > 0.0 ? vec4(sum.rgb / sum.a, sum.a / 36.0) : vec4(0.0);
}

vec4 nano() {
    vec4 c = smoothly();
    if (nanoPiece == 1) {
        // The face: it looks left, looks right and blinks.
        float t = fract(nanoTime / 40.0 + 0.93);
        float look = t > 0.62 && t < 0.72 ? -0.3 : t > 0.74 && t < 0.84 ? 0.3 : 0.0;
        float high = t > 0.88 && t < 0.92 || t > 0.2 && t < 0.23 ? 0.12 : 0.95;
        vec2 at = nanoPlace / 13.0118 + vec2(1.7, 1.95);
        float one = max(length(dFdx(at)), length(dFdy(at))), top = 0.8 + 0.5 * (0.95 - high);
        float face = max(box(at, vec4(1.05 + look, top, 0.45, high), one),
                max(box(at, vec4(1.95 + look, top, 0.45, high), one), box(at, vec4(1.25 + 0.6 * look, 2.05, 0.95, 0.3), one)));
        c.rgb = mix(c.rgb, vec3(59.0, 26.0, 12.0) / 255.0, face);
    } else if (nanoPiece == 2) {
        // One dot after the other lights up.
        float wave = cos(6.2831853 * (nanoTime / 20.0 - floor(nanoPlace.x * 2.9999) / 3.0));
        c.rgb *= 0.3 + 0.7 * smoothstep(-0.5, 1.0, wave);
    }
    return c;
}
#endif

void main() {
    #ifdef IS_GRAYSCALE
    vec4 texColor = texture(Sampler0, texCoord0).rrrr;
    #else
    vec4 texColor = texture(Sampler0, texCoord0);
    #endif

    #ifdef IS_GUI
    if (nanoPiece > 0) {
        // No shadow under the pieces of the teleport screen.
        if (nanoPiece < 3 && vertexColor.r < 0.5) {
            discard;
        }
        texColor = nano();
    }
    #endif

    vec4 color = texColor * vertexColor * ColorModulator;

    if (color.a < 0.1) {
        discard;
    }

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
