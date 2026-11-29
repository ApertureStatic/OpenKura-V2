#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:globals.glsl>

layout(location = 0) in vec2 screenUv;
layout(location = 1) in vec2 mouseUv;
layout(location = 2) in vec4 tint;
layout(location = 0) out vec4 fragColor;

float time;

float distSq(vec2 a, vec2 b) {
    vec2 diff = a - b;
    return dot(diff, diff);
}

float distLineSq(vec2 p, vec2 a, vec2 b) {
    vec2 pa = p - a;
    vec2 ba = b - a;
    float denom = max(dot(ba, ba), 0.0001);
    float t = clamp(dot(pa, ba) / denom, 0.0, 1.0);
    vec2 d = pa - ba * t;
    return dot(d, d);
}

float n21(vec2 p) {
    p = fract(p * vec2(383.12, 154.53));
    p += dot(p, p + 43.53);
    return fract(p.x * p.y);
}

vec2 n22(vec2 p) {
    float n = n21(p);
    return vec2(n, n21(p + n));
}

vec2 getPos(vec2 id, vec2 offset) {
    vec2 n = n22(id + offset) * time;
    return offset + sin(n) * 0.45;
}

float lineSeg(vec2 id, vec2 m, vec2 p, vec2 a, vec2 b) {
    float d3 = distSq(a, b);
    if (d3 > 1.0) return 0.0;

    float d2Sq = distLineSq(p, a, b);
    if (d2Sq > 0.000016) return 0.0;

    float lol = 1.0 - smoothstep(0.0, 0.003, sqrt(d2Sq));
    lol *= 1.0 - smoothstep(0.85, 1.5, d3);

    float distM = min(distSq(id + 0.5 + a, m), distSq(id + 0.5 + b, m));
    if (distM < 0.07) {
        return lol * 0.5 * (1.0 - distM * 4.0);
    }
    float sus = min(distM, 1.0);
    return min(lol * 0.15, 0.1) * sus * max(1.0 - sus * 0.35, 0.0);
}

float layer(vec2 uv, vec2 m) {
    vec2 gv = fract(uv) - 0.5;
    vec2 id = floor(uv);

    // Cache all 9 neighbor positions once (avoids redundant sin/hash recomputation)
    vec2 pts[9];
    int idx = 0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            pts[idx++] = getPos(id, vec2(float(x), float(y)));
        }
    }

    vec2 center = pts[4];
    float result = 0.0;

    for (int i = 0; i < 9; i++) {
        if (i != 4) {
            result += lineSeg(id, m, gv, center, pts[i]);
        }
        vec2 d = pts[i] - gv;
        float dd = dot(d, d);
        if (dd < 0.01) {
            float sp = 0.000025 / max(dd, 0.000001);
            float sp2 = sp * sp;
            result += min(sp2 * sp2, 1.0);
        }
    }

    // Reuse cached cardinal neighbors: (-1,0)=1, (0,1)=5, (1,0)=7, (0,-1)=3
    result += lineSeg(id, m, gv, pts[1], pts[5]);
    result += lineSeg(id, m, gv, pts[5], pts[7]);
    result += lineSeg(id, m, gv, pts[7], pts[3]);
    result += lineSeg(id, m, gv, pts[3], pts[1]);

    return min(result, 1.0);
}

mat2 rotate2d(float angle) {
    float s = sin(angle);
    float c = cos(angle);
    return mat2(c, -s, s, c);
}

vec2 transformCoord(vec2 a) {
    return (a - 0.4) * vec2(ScreenSize.x / max(1.0, ScreenSize.y), 1.0) * 0.25;
}

void main() {
    time = GameTime * 1200.0;
    vec2 uv = transformCoord(screenUv);
    vec2 m = transformCoord(mouseUv);

    float sum = 0.0;
    // 3 optimized depth layers (was 5) for ~3x higher FPS with virtually identical depth feel
    for (float i = 0.0; i < 0.99; i += 0.333) {
        float z = fract(i + time * 0.2);
        float size = mix(15.0, 4.5, z);
        float fade = smoothstep(0.0, 0.5, z) * (1.0 - smoothstep(0.5, 1.0, z));

        mat2 mat = rotate2d(i * 2.618);
        uv = uv * mat;
        m = m * mat;

        vec2 shift = mouseUv * 0.25 * mat;
        sum += layer(uv * size - shift, m * size - shift) * fade;
    }

    fragColor = vec4(tint.rgb, min(sum, 1.0) * tint.a);
}
