#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:globals.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec3 Normal;
layout(location = 3) in float LineWidth;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) noperspective out float lineSide;
layout(location = 2) flat out float halfWidth;

const float VIEW_SHRINK = 1.0 - (1.0 / 256.0);
const mat4 VIEW_SCALE = mat4(
    VIEW_SHRINK, 0.0, 0.0, 0.0,
    0.0, VIEW_SHRINK, 0.0, 0.0,
    0.0, 0.0, VIEW_SHRINK, 0.0,
    0.0, 0.0, 0.0, 1.0
);
const float AA_PADDING = 1.0;

void main() {
    vec4 linePosStart = ProjMat * VIEW_SCALE * ModelViewMat * vec4(Position + ModelOffset, 1.0);
    vec4 linePosEnd = ProjMat * VIEW_SCALE * ModelViewMat * vec4(Position + ModelOffset + Normal, 1.0);

    vec3 ndc1 = linePosStart.xyz / linePosStart.w;
    vec3 ndc2 = linePosEnd.xyz / linePosEnd.w;

    vec2 screenDelta = (ndc2.xy - ndc1.xy) * ScreenSize;
    float lenSq = dot(screenDelta, screenDelta);
    vec2 lineScreenDirection = lenSq > 1e-6 ? screenDelta * inversesqrt(lenSq) : vec2(1.0, 0.0);

    halfWidth = max(LineWidth, 1.0) * 0.5;
    float expandedHalfWidth = halfWidth + AA_PADDING;
    vec2 lineOffset = vec2(-lineScreenDirection.y, lineScreenDirection.x) * (expandedHalfWidth * 2.0) / ScreenSize;

    if (lineOffset.x < 0.0) {
        lineOffset *= -1.0;
    }

    if (gl_VertexIndex % 2 == 0) {
        gl_Position = vec4((ndc1 + vec3(lineOffset, 0.0)) * linePosStart.w, linePosStart.w);
        lineSide = expandedHalfWidth;
    } else {
        gl_Position = vec4((ndc1 - vec3(lineOffset, 0.0)) * linePosStart.w, linePosStart.w);
        lineSide = -expandedHalfWidth;
    }

    vertexColor = Color;
}
