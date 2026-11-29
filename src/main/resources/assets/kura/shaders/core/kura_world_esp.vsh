#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;

layout(location = 0) out vec4 vertexColor;
layout(location = 1) out float viewDistance;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position + ModelOffset, 1.0);
    gl_Position = ProjMat * viewPos;
    vertexColor = Color;
    viewDistance = length(viewPos.xyz);
}
