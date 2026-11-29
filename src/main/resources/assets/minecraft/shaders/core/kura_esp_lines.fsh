#version 150

#moj_import <fog.glsl>

uniform vec4 ColorModulator;
uniform float LineWidth;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;

in float vertexDistance;
in vec4 vertexColor;
in float lineSide;

out vec4 fragColor;

void main() {
    float halfWidth = LineWidth * 0.5;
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
    fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
}
