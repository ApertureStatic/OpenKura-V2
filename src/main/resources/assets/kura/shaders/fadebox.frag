#version 330 core

uniform vec3 minBox;
uniform vec3 maxBox;
uniform vec4 color1;
uniform vec4 color2;

in vec3 position;
out vec4 fragColor;

void main() {
    float height = max(maxBox.y - minBox.y, 0.00001);
    float fade = clamp((position.y - minBox.y) / height, 0.0, 1.0);
    fragColor = mix(color1, color2, fade);
}
