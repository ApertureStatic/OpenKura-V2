#version 330 core

in vec2 vLocalPos;

uniform vec2 uHalfSize;
uniform vec4 uRadii;       // (rTL, rTR, rBR, rBL)
uniform vec4 uFillColor;
uniform vec4 uBorderColor;
uniform float uBorderWidth;
uniform float uSoftness;   // 0.0 for crisp AA fill/border; > 0.0 for soft SDF elevation shadow

out vec4 fragColor;

float pickRadius(vec2 p, vec4 r) {
    if (p.x >= 0.0) {
        return (p.y >= 0.0) ? r.z : r.y; // BR : TR
    } else {
        return (p.y >= 0.0) ? r.w : r.x; // BL : TL
    }
}

float sdRoundedBox(vec2 p, vec2 halfSize, vec4 radii) {
    float rad = pickRadius(p, radii);
    vec2 q = abs(p) - halfSize + vec2(rad);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - rad;
}

void main() {
    float dist = sdRoundedBox(vLocalPos, uHalfSize, uRadii);

    if (uSoftness > 0.01) {
        float cov = 1.0 - smoothstep(-uSoftness * 0.25, uSoftness, dist);
        float alpha = uFillColor.a * cov * cov;
        if (alpha <= 0.002) discard;
        fragColor = vec4(uFillColor.rgb, alpha);
        return;
    }

    // Analytical isotropic subpixel AA width (automatically adapts to DPI, GUI scale & MatrixStack scale)
    float aa = max(length(vec2(dFdx(dist), dFdy(dist))), 0.001);
    float outerCov = 1.0 - smoothstep(-aa * 0.6, aa * 0.6, dist);

    float fillAlpha = uFillColor.a * outerCov;
    float borderAlpha = 0.0;
    if (uBorderWidth > 0.001 && uBorderColor.a > 0.001) {
        float innerCov = 1.0 - smoothstep(-aa * 0.6, aa * 0.6, dist + uBorderWidth);
        float ringCov = clamp(outerCov - innerCov, 0.0, 1.0);
        borderAlpha = uBorderColor.a * ringCov;
    }

    float outAlpha = borderAlpha + fillAlpha * (1.0 - borderAlpha);
    if (outAlpha <= 0.002) discard;

    vec3 outRgb = (uBorderColor.rgb * borderAlpha + uFillColor.rgb * fillAlpha * (1.0 - borderAlpha)) / outAlpha;
    fragColor = vec4(outRgb, outAlpha);
}
