#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec4 vertexColor;
layout(location = 1) noperspective in float lineSide;
layout(location = 2) flat in float halfWidth;

layout(location = 0) out vec4 fragColor;

void main() {
    float dist = abs(lineSide);
    float aa = clamp(fwidth(lineSide), 0.75, 1.0);
    float edge0 = max(0.0, halfWidth - aa);
    float edge1 = halfWidth + aa;
    float coverage = 1.0 - smoothstep(edge0, edge1, dist);
    if (coverage <= 0.001) {
        discard;
    }

    vec4 color = vertexColor * ColorModulator;
    color.a *= coverage;
    fragColor = color;
}
