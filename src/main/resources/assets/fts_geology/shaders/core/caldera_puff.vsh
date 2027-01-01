#version 150

// The caldera preview's bomb puffs (ClientCalderaBombs), as the game's position_tex_color draws them, with how far
// ahead of the eye each point lies kept for the fragment's test against Distant Horizons' far terrain.
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in ivec2 UV2;                  // x: how far the puff lies behind the eruption's ash or in it, 0 to 255

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 texCoord0;
out vec4 vertexColor;
out float ahead;
flat out float behind;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;
    texCoord0 = UV0;
    vertexColor = Color;
    ahead = -view.z;
    behind = float(UV2.x) / 255.0;
}
