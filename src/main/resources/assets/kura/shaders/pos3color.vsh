#version 330 core

layout (location = 0) in vec3 pos;
layout (location = 1) in vec4 color;
out vec3 position;
out vec4 vertexColor;

uniform mat4 projection;
uniform mat4 modelView;

void main() {
    gl_Position = projection * modelView * vec4(pos, 1.0);
    position = pos;
    vertexColor = color;
}
