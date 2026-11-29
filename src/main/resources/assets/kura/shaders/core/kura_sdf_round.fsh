#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 localPos;
layout(location = 1) flat in vec2 halfSize;
layout(location = 2) flat in vec4 radii;
layout(location = 3) flat in vec4 fillColor;
layout(location = 4) flat in vec4 borderColor;
layout(location = 5) flat in float edgeEffect;

layout(location = 0) out vec4 fragColor;

float sdRoundedBox(vec2 position) {
    float radius = position.x >= 0.0
        ? (position.y >= 0.0 ? radii.z : radii.y)
        : (position.y >= 0.0 ? radii.w : radii.x);
    vec2 delta = abs(position) - halfSize + vec2(radius);
    return min(max(delta.x, delta.y), 0.0) + length(max(delta, 0.0)) - radius;
}

void main() {
    float dist = sdRoundedBox(localPos);
    if (edgeEffect > 0.01) {
        float coverage = 1.0 - smoothstep(-edgeEffect * 0.25, edgeEffect, dist);
        float alpha = fillColor.a * coverage * coverage;
        if (alpha <= 0.002) discard;
        fragColor = vec4(fillColor.rgb, alpha);
        return;
    }

    float aa = max(length(vec2(dFdx(dist), dFdy(dist))), 0.001);
    float outerCoverage = 1.0 - smoothstep(-aa * 0.6, aa * 0.6, dist);
    float fillAlpha = fillColor.a * outerCoverage;
    float strokeAlpha = 0.0;
    if (edgeEffect < -0.001 && borderColor.a > 0.001) {
        float innerCoverage = 1.0 - smoothstep(-aa * 0.6, aa * 0.6, dist - edgeEffect);
        strokeAlpha = borderColor.a * clamp(outerCoverage - innerCoverage, 0.0, 1.0);
    }

    float alpha = strokeAlpha + fillAlpha * (1.0 - strokeAlpha);
    if (alpha <= 0.002) discard;
    vec3 rgb = (borderColor.rgb * strokeAlpha + fillColor.rgb * fillAlpha * (1.0 - strokeAlpha)) / alpha;
    fragColor = vec4(rgb, alpha);
}
