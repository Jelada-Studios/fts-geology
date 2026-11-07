#version 150

// Lays the caldera preview's ash, drawn at half the screen's size with its colour already multiplied by its opacity,
// over the scene.
in vec2 screenUV;
uniform sampler2D Cloud;
out vec4 fragColor;

void main() {
    vec4 c = texture(Cloud, screenUV);
    if (c.a < 0.002) discard;
    fragColor = c;
}
