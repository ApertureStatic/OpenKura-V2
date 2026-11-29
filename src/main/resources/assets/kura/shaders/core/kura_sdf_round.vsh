#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in uvec2 UV1;
layout(location = 4) in vec2 UV2;
layout(location = 5) in vec2 UV3;
layout(location = 6) in float LineWidth;

layout(location = 0) out vec2 localPos;
layout(location = 1) flat out vec2 halfSize;
layout(location = 2) flat out vec4 radii;
layout(location = 3) flat out vec4 fillColor;
layout(location = 4) flat out vec4 borderColor;
layout(location = 5) flat out float edgeEffect;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(vec3(Position.xy, 0.0) + ModelOffset, 1.0);
    localPos = UV0;
    edgeEffect = Position.z;
    halfSize = abs(UV0) - vec2(edgeEffect > 0.01 ? edgeEffect + 2.0 : 1.5);
    radii = vec4(UV3, UV2);
    fillColor = vec4(Color.rgb, Color.a * LineWidth);
    borderColor = vec4(float(UV1.y & 255u), float(UV1.x >> 8u), float(UV1.x & 255u), float(UV1.y >> 8u)) / 255.0;
    borderColor.a *= LineWidth;
}
