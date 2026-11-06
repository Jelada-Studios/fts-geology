#version 150

in vec2 cloudUV;
in vec4 material;
uniform float PlumeTime;
out vec4 fragColor;

float hash21(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float noise21(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 w = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash21(i), hash21(i + vec2(1, 0)), w.x),
               mix(hash21(i + vec2(0, 1)), hash21(i + 1.0), w.x), w.y);
}

void main() {
    vec2 p = cloudUV * 2.0 - 1.0;
    float r = length(p);
    if (r > 0.99) discard;

    float seed = material.b * 47.0;
    vec2 q = p * 3.7 + vec2(seed, -PlumeTime * 0.21);
    float large = noise21(q);
    float billows = large * 0.57 + noise21(q * 2.07 + 9.0) * 0.27
            + noise21(q * 4.23 - 6.0) * 0.11 + noise21(q * 8.31) * 0.05;
    float edge = 0.86 - r + (billows - 0.53) * 0.46;
    float density = smoothstep(0.0, 0.21, edge);
    if (density < 0.008) discard;

    float lit = clamp(0.50 + 0.36 * p.y + 1.7 * (billows - noise21(q + vec2(-0.28, 0.41))), 0.0, 1.0);
    vec3 deepAsh = vec3(0.105, 0.091, 0.085);
    vec3 litAsh = vec3(0.56, 0.50, 0.44);
    vec3 colour = mix(deepAsh, litAsh, lit * (0.53 + material.r * 0.58));
    colour += vec3(0.075, 0.087, 0.111) * smoothstep(0.15, 0.9, p.y);
    // Incandescence comes through gaps at the base and breaks up in the rolling ash.
    float hot = material.g * smoothstep(0.43, 0.78, billows) * (1.0 - smoothstep(0.1, 0.9, r));
    hot *= 0.72 + 0.28 * noise21(q * 2.3 + PlumeTime * 0.8);
    colour += vec3(1.35, 0.37, 0.055) * hot;

    // Short, seeded electrical discharges. Shade both the narrow channel and the ash around it.
    float clock = PlumeTime * 0.82 + material.b * 9.7;
    float burst = floor(clock);
    float selected = step(0.80, hash21(vec2(seed, burst)));
    float life = fract(clock);
    float flash = selected * max(exp(-life * 41.0), 0.55 * exp(-abs(life - 0.10) * 65.0));
    if (flash > 0.07) {
        float path = (noise21(vec2(p.y * 9.0, burst + seed)) - 0.5) * 0.47;
        float distance = abs(p.x - path + p.y * 0.28);
        float lengthMask = 1.0 - smoothstep(0.30, 0.55, abs(p.y));
        float branch = abs(p.x - path + p.y * 0.28 - max(0.0, p.y) * 0.62);
        float aa = max(fwidth(p.x) * 0.9, 0.007);
        float line = 1.0 - smoothstep(aa, aa * 2.1, distance);
        line += (1.0 - smoothstep(aa * 0.65, aa * 1.7, branch))
                * smoothstep(0.02, 0.09, p.y) * 0.65;
        colour += vec3(0.37, 0.42, 0.75) * flash * exp(-distance * 7.5) * lengthMask;
        colour += vec3(0.73, 0.83, 1.0) * flash * line * lengthMask;
    }
    fragColor = vec4(colour, density * material.a);
}
