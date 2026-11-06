#version 150

in vec3 Position;
uniform vec2 RayScale;
uniform mat4 ViewToWorld;
out vec3 worldRay;
out vec2 screenUV;

void main() {
    vec3 view = vec3(Position.xy * RayScale, -1.0);
    worldRay = (ViewToWorld * vec4(view, 0.0)).xyz;
    screenUV = Position.xy * 0.5 + 0.5;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
