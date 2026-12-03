#version 150

#moj_import <fog.glsl>

// The weather's clouds (CloudRenderer) in the mod's own pass under Distant Horizons, as the game's
// rendertype_clouds draws its clouds, with how far ahead of the eye each point lies kept for the fragment's
// test against Distant Horizons' far terrain.
in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;

out vec2 texCoord0;
out float vertexDistance;
out vec4 vertexColor;
out float ahead;

void main() {
    vec4 view = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * view;

    texCoord0 = UV0;
    vertexDistance = fog_distance(view.xyz, FogShape);
    vertexColor = Color;
    ahead = -view.z;
}
