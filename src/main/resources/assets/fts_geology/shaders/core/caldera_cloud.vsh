#version 150

in vec3 Position;
uniform mat4 InverseProjection;
uniform mat4 ViewToWorld;
out vec3 worldRay;
out vec2 screenUV;

void main() {
    // Through the whole projection, view bobbing and all, so the cloud sways with the terrain and not against it.
    vec4 far = InverseProjection * vec4(Position.xy, 1.0, 1.0);
    worldRay = (ViewToWorld * vec4(far.xyz / far.w, 0.0)).xyz;
    screenUV = Position.xy * 0.5 + 0.5;
    gl_Position = vec4(Position.xy, 0.0, 1.0);
}
