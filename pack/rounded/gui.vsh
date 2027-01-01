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
layout(location = 1) out vec2 boxPos;
// 1 at this corner of the box and 0 at the three others.
layout(location = 2) out vec4 boxCorner;
layout(location = 3) flat out float guiWidth;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    vertexColor = Color;

    // A box is four corners that follow each other. Which of them comes first is not known here: the game puts boxes behind
    // other things in one buffer, and with mods somewhere else again. So gui.fsh finds the edges from how these four change.
    boxPos = Position.xy;
    int corner = gl_VertexIndex % 4;
    boxCorner = vec4(corner == 0, corner == 1, corner == 2, corner == 3);
    guiWidth = ceil(2.0 / abs(ProjMat[0][0]) - 0.01);
}
