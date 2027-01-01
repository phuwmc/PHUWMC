#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.3's own core/gui.fsh. It draws every plain box of the interface; only those of the scoreboard and the tab
// list lose a few pixels at their outer corners. Anything that isn't exactly one of those is drawn as always.

// Can't moj_import in things used during startup, when resource packs don't exist.
// This is a copy of dynamicimports.glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in vec2 boxPos;
layout(location = 2) in vec4 boxCorner;
layout(location = 3) flat in float guiWidth;

layout(location = 0) out vec4 fragColor;

bool is(float a, float b) {
    return abs(a - b) < 0.001;
}

/** Whether this pixel is one of the five cut away at a corner: three in the first row, one in the two after it. */
bool cut(float fromSide, float fromEnd) {
    float x = floor(max(fromSide, 0.0)), y = floor(max(fromEnd, 0.0));
    return min(x, y) == 0.0 && max(x, y) < 3.0;
}

bool rounded() {
    if (vertexColor.r + vertexColor.g + vertexColor.b > 0.0) {
        return false;
    }
    bool title = is(vertexColor.a, 102.0 / 255.0), lines = is(vertexColor.a, 76.0 / 255.0), tab = is(vertexColor.a, 128.0 / 255.0);
    if (!title && !lines && !tab) {
        return false;
    }
    // In each of the box's two triangles one corner's value changes only from side to side and another's only from top to
    // bottom, and both go from 0 to 1 over the whole box: that gives its size, and where in it this pixel is.
    vec2 pixel = vec2(dFdx(boxPos.x), dFdy(boxPos.y));
    vec4 across = dFdx(boxCorner) / pixel.x, down = dFdy(boxCorner) / pixel.y;
    vec4 a = abs(across), d = abs(down);
    float perWidth = max(max(a.x, a.y), max(a.z, a.w)), perHeight = max(max(d.x, d.y), max(d.z, d.w));
    vec4 isA = step(0.5 * perWidth, a), isD = step(0.5 * perHeight, d);
    vec4 onlyA = isA * (1.0 - isD), onlyD = isD * (1.0 - isA);
    float u = dot(onlyA, mix(1.0 - boxCorner, boxCorner, step(0.0, across))), v = dot(onlyD, mix(1.0 - boxCorner, boxCorner, step(0.0, down)));
    float left = floor(boxPos.x - u / perWidth + 0.5), right = floor(boxPos.x + (1.0 - u) / perWidth + 0.5);
    float side = min(boxPos.x - left, right - boxPos.x);
    if (side >= 3.0) {
        return false;
    }
    float top = floor(boxPos.y - v / perHeight + 0.5), bottom = floor(boxPos.y + (1.0 - v) / perHeight + 0.5);
    bool roundTop = false, roundBottom = false;
    if (tab) {
        // The tab list is in the middle, 9 from the top, in lines of 9. Its header, names and footer are three boxes: their
        // tops are 0, 1 and 2 past a multiple of 9.
        if (abs(left + right - guiWidth) > 1.0) {
            return false;
        }
        roundTop = top == 9.0;
        roundBottom = top > 9.0 && mod(top, 9.0) == 2.0 && mod(bottom - top, 9.0) == 1.0;
    } else {
        // The scoreboard ends one pixel from the right of the screen: a box for the title and one for the lines.
        if (right != guiWidth - 1.0) {
            return false;
        }
        roundTop = title && bottom - top == 9.0;
        roundBottom = lines;
    }
    return roundTop && cut(side, boxPos.y - top) || roundBottom && cut(side, bottom - boxPos.y);
}

void main() {
    vec4 color = vertexColor;
    if (color.a == 0.0 || rounded()) {
        discard;
    }
    fragColor = color * ColorModulator;
}
