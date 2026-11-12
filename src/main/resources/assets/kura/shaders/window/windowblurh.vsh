#version 330 core

uniform mat4 projection;
uniform mat4 modelView;
uniform vec2 resolution;

layout (location = 0) in vec3 vertexPos;

out vec2 coord0;
out vec4 coords[10];

void main() {
    vec2 uv = 1.0 / resolution;
    float offset1 = 1.0 * uv.x;
    float offset2 = 2.0 * uv.x;
    float offset3 = 3.0 * uv.x;
    float offset4 = 4.0 * uv.x;
    float offset5 = 5.0 * uv.x;
    float offset6 = 6.0 * uv.x;
    float offset7 = 7.0 * uv.x;
    float offset8 = 8.0 * uv.x;
    float offset9 = 9.0 * uv.x;
    float offset10 = 10.0 * uv.x;

    gl_Position = projection * modelView * vec4(vertexPos, 1.0);

    coord0 = gl_Position.xy / gl_Position.w * 0.5 + 0.5;
    coords[0] = vec4(coord0.x - offset1, coord0.y, coord0.x + offset1, coord0.y);
    coords[1] = vec4(coord0.x - offset2, coord0.y, coord0.x + offset2, coord0.y);
    coords[2] = vec4(coord0.x - offset3, coord0.y, coord0.x + offset3, coord0.y);
    coords[3] = vec4(coord0.x - offset4, coord0.y, coord0.x + offset4, coord0.y);
    coords[4] = vec4(coord0.x - offset5, coord0.y, coord0.x + offset5, coord0.y);
    coords[5] = vec4(coord0.x - offset6, coord0.y, coord0.x + offset6, coord0.y);
    coords[6] = vec4(coord0.x - offset7, coord0.y, coord0.x + offset7, coord0.y);
    coords[7] = vec4(coord0.x - offset8, coord0.y, coord0.x + offset8, coord0.y);
    coords[8] = vec4(coord0.x - offset9, coord0.y, coord0.x + offset9, coord0.y);
    coords[9] = vec4(coord0.x - offset10, coord0.y, coord0.x + offset10, coord0.y);
}