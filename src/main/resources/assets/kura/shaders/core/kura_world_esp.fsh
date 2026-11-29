#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) in float viewDistance;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 color = vertexColor * ColorModulator;
    // Gentle distance fade beyond 64 blocks so distant ESP boxes stay clean
    float distFade = 1.0 - smoothstep(64.0, 160.0, viewDistance) * 0.45;
    color.a *= distFade;
    if (color.a <= 0.002) {
        discard;
    }
    fragColor = color;
}
