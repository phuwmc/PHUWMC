#version 330
#extension GL_ARB_separate_shader_objects : require

// Minecraft 26.3's own core/gui.vsh, with what gui.fsh needs to round the corners of the scoreboard and the tab list.

// Can't moj_import in things used during startup, when resource packs don't exist.
// This is a copy of dynamicimports.glsl and projection.glsl
layout(std140) uniform DynamicTransforms {
    mat4 ModelViewMat;
    mat4 TextureMat;
    vec4 ColorModulator;
    vec3 ModelOffset;
};
layout(std140) uniform Projection {
    mat4 ProjMat;
};

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
// The position, and the edges of the box: each is its value times a weight that is 1 at that edge and 0 at the other.
layout(location = 1) out vec2 boxPos;
layout(location = 2) out vec4 boxX;
layout(location = 3) out vec4 boxY;
layout(location = 4) flat out float guiWidth;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;

    // A box is four corners: top left, bottom left, bottom right, top right.
    int corner = gl_VertexIndex % 4;
    float right = corner >= 2 ? 1.0 : 0.0;
    float bottom = corner == 1 || corner == 2 ? 1.0 : 0.0;
    boxPos = Position.xy;
    boxX = vec4(Position.x * (1.0 - right), 1.0 - right, Position.x * right, right);
    boxY = vec4(Position.y * (1.0 - bottom), 1.0 - bottom, Position.y * bottom, bottom);
    guiWidth = ceil(2.0 / abs(ProjMat[0][0]) - 0.01);
}
