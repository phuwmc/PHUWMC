#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.3's own core/text.vsh, with the moving logo and dots of the teleport screen (pack/loading). Every other letter
// is drawn as always. The logo's pictures have a mark in their four corners (see pack/loading/README.md).

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

#ifdef IS_GUI
#include <minecraft:globals.glsl>

uniform sampler2D Sampler0;
// Where in the picture this is, in pixels of the interface from the middle of the logo (or from the middle of the picture).
layout(location = 4) out vec2 nanoPlace;
layout(location = 5) out float nanoTime;
// 0: a letter like any other, 1: the logo that hops, 2: the dots, 3: a picture that stands still.
layout(location = 6) flat out int nanoPiece;

const float PI = 3.14159265;

float ease(float x) {
    return 0.5 - 0.5 * cos(PI * clamp(x, 0.0, 1.0));
}

/** The logo's hop, two seconds long: it crouches, jumps, lands and rests. */
vec2 hop(vec2 place, float t) {
    const float ONE = 7.9;                       // pixels of the interface in one unit of the drawing
    vec2 size = vec2(1.0);
    float up = 0.0, turn = -6.0;
    if (t < 0.12) {
        float e = ease(t / 0.12);
        size = vec2(1.0 + 0.10 * e, 1.0 - 0.12 * e);
    } else if (t < 0.46) {
        float u = (t - 0.12) / 0.34;
        up = -2.76 * u * (1.0 - u);
        size = vec2(0.94 + 0.06 * u, 1.08 - 0.08 * u);
        turn = -6.0 + 12.0 * sin(PI * u);
    } else if (t < 0.58) {
        float b = sin(PI * (t - 0.46) / 0.12);
        size = vec2(1.0 + 0.14 * b, 1.0 - 0.16 * b);
    } else {
        float b = 0.02 * sin(2.0 * PI * (t - 0.58) / 0.42);
        size = vec2(1.0 - b, 1.0 + b);
    }
    float c = cos(radians(turn)), s = sin(radians(turn));
    mat2 turned = mat2(c, s, -s, c);
    // It stands on its lower edge: that point stays where it is while the logo is squashed.
    return ONE * (vec2(0.2027, 2.1693 + up) + size * (vec2(0.0, -2.6047) + turned * vec2(-0.2471, 0.4118))) + size * (turned * place);
}
#endif

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    sphericalVertexDistance = fog_spherical_distance(Position);
    cylindricalVertexDistance = fog_cylindrical_distance(Position);
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
#else
    vertexColor = Color;
#endif
    texCoord0 = UV0;

#ifdef IS_GUI
    nanoPlace = vec2(0.0);
    nanoTime = 0.0;
    nanoPiece = 0;
    ivec4 mark = ivec4(round(textureLod(Sampler0, UV0, 0.0) * 255.0));
    if (mark.r == 78 && mark.g == 71 && mark.a == 5 && mark.b >= 4 && mark.b < 16) {
        int corner = mark.b % 4;
        vec2 side = vec2(corner == 1 || corner == 2, corner >= 2);
        nanoPiece = mark.b / 4;
        // Without a world there is no clock, and everything rests.
        float ticks = GameTime * 24000.0;
        nanoTime = ticks < 1.0 ? 0.0 : ticks;
        if (nanoPiece == 1) {
            nanoPlace = vec2(-32.065, -32.5) + side * vec2(64.13, 71.0);
            vec2 moved = Position.xy - nanoPlace + hop(nanoPlace, fract(nanoTime / 40.0 + 0.93));
            gl_Position = ProjMat * ModelViewMat * vec4(moved, Position.z, 1.0);
        } else {
            nanoPlace = side;
        }
    }
#endif
}
