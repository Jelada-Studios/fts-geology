#version 150

in vec3 worldRay;
uniform vec3 Eye;
uniform vec2 Drift;
uniform vec4 Shape; // rise, front half-widths, upper spread
uniform float PlumeTime;
uniform float Opacity;
uniform float Seed;
uniform float Detail;
out vec4 fragColor;

float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise31(vec3 p) {
    vec3 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec4 z0 = vec4(hash31(i), hash31(i + vec3(1,0,0)),
                   hash31(i + vec3(0,1,0)), hash31(i + vec3(1,1,0)));
    vec4 z1 = vec4(hash31(i + vec3(0,0,1)), hash31(i + vec3(1,0,1)),
                   hash31(i + vec3(0,1,1)), hash31(i + vec3(1,1,1)));
    vec4 h = mix(z0, z1, f.z);
    return mix(mix(h.x, h.y, f.x), mix(h.z, h.w, f.x), f.y);
}

// Positive inside. Smooth unions keep the basal surge and rising head in the same ash mass.
float ellipsoid(vec3 p, vec3 radius) {
    return (1.0 - length(p / radius)) * min(radius.x, min(radius.y, radius.z));
}

float unite(float a, float b, float width) {
    float h = max(width - abs(a - b), 0.0) / width;
    return max(a, b) + h * h * width * 0.25;
}

float envelope(vec3 p, float rise) {
    float lift = clamp(p.y / (rise + 0.2), 0.0, 1.0);
    vec3 rising = p;
    rising.xz -= Drift * lift * lift * 0.62;
    float rootWidth = 0.22 + 0.25 * rise + 0.10 * Shape.y;
    float root = ellipsoid(rising - vec3(0, rise * 0.38, 0),
                          vec3(rootWidth, rise * 0.59 + 0.16, rootWidth * 0.94));
    float headWidth = 0.26 + rise * 0.31 + Shape.w * 0.55;
    float head = ellipsoid(rising - vec3(0, rise * 0.68, 0),
                          vec3(headWidth, 0.21 + rise * 0.46 + Shape.w * 0.09, headWidth * 0.92));
    float ground = ellipsoid(p - vec3(0, 0.13 + rise * 0.045, 0),
                            vec3(0.28 + Shape.y, 0.30 + 0.12 * Shape.y, 0.28 + Shape.z));
    return min(unite(unite(root, head, 0.56), ground, 0.45), p.y + 0.11);
}

void main() {
    vec3 ray = normalize(worldRay);
    float rise = max(Shape.x, 0.06);
    // The conservative bounds enclose the widest billows, including wind and silhouette noise.
    float halfX = max(Shape.y + 1.25, 1.40 + rise * 0.32 + Shape.w * 0.55);
    float halfZ = max(Shape.z + 1.25, 1.40 + rise * 0.32 + Shape.w * 0.55);
    vec3 low = vec3(-halfX + min(0.0, Drift.x), -0.13, -halfZ + min(0.0, Drift.y));
    vec3 high = vec3(halfX + max(0.0, Drift.x), 1.0 + 1.16 * rise + 0.09 * Shape.w,
                     halfZ + max(0.0, Drift.y));
    vec3 inverse = 1.0 / mix(vec3(0.00001), ray, greaterThan(abs(ray), vec3(0.00001)));
    vec3 a = (low - Eye) * inverse, b = (high - Eye) * inverse;
    vec3 nearSide = min(a, b), farSide = max(a, b);
    float enter = max(0.0, max(nearSide.x, max(nearSide.y, nearSide.z)));
    float exitRay = min(farSide.x, min(farSide.y, farSide.z));
    if (exitRay <= enter) discard;

    int steps = int(mix(20.0, 36.0, Detail));
    float ds = (exitRay - enter) / float(steps);
    vec3 colour = vec3(0);
    float transmittance = 1.0;
    float clock = PlumeTime * 0.63;
    float burst = floor(clock);
    float flash = step(0.24, hash31(vec3(burst, Seed, 19.0))) * exp(-fract(clock) * 32.0);
    vec2 strike = (vec2(hash31(vec3(burst, Seed, 3.0)), hash31(vec3(burst, Seed, 8.0))) - 0.5)
            * (0.2 + rise * 0.55) + Drift * 0.18;
    float strikeY = (0.35 + 0.46 * hash31(vec3(burst, Seed, 2.0))) * rise;

    for (int i = 0; i < steps; i++) {
        vec3 p = Eye + ray * (enter + (float(i) + 0.5) * ds);
        float shape = envelope(p, rise);
        if (shape < -0.30) continue;
        // Upward rolling turbulence with coarse billows and smaller, independently moving eddies.
        vec3 q = p * 2.6 + vec3(Seed, -PlumeTime * 0.23, -Seed * 0.71);
        float coarse = noise31(q);
        float detail = noise31(q * 2.07 + vec3(5, 8, -3));
        float fine = Detail > 0.25 ? noise31(q * 4.3 - 8.0) : 0.5;
        float billows = 0.61 * coarse + 0.27 * detail + 0.12 * fine;
        float ash = smoothstep(-0.11, 0.23, shape + (billows - 0.52) * 0.77);
        if (ash < 0.008) continue;

        float light = clamp(0.25 + 0.37 * p.y / (rise + 0.4) + (billows - 0.43) * 1.6, 0.0, 1.0);
        vec3 shade = mix(vec3(0.10, 0.08, 0.072), vec3(0.61, 0.55, 0.49), light);
        shade += vec3(0.015, 0.030, 0.046) * smoothstep(0.25, 2.8, p.y);
        float heat = exp(-length(p.xz) * 1.55 - max(p.y, 0.0) * 2.0 - PlumeTime / 73.0);
        shade += vec3(2.05, 0.58, 0.085) * heat * smoothstep(0.40, 0.76, billows);
        if (flash > 0.05 && abs(p.y - strikeY) < 0.66) {
            float bend = (noise31(vec3(p.y * 9.0, burst, Seed)) - 0.5) * 0.55;
            vec2 bolt = strike + vec2(bend, bend * 0.35);
            float d = length(p.xz - bolt);
            float branch = length(p.xz - bolt - vec2(0.42, -0.28) * max(p.y - strikeY, 0.0));
            float glow = exp(-7.0 * d) + 2.6 * exp(-26.0 * min(d, branch + 0.035));
            shade += vec3(0.65, 0.74, 1.15) * flash * glow
                    * (1.0 - smoothstep(0.31, 0.66, abs(p.y - strikeY)));
        }
        float alpha = 1.0 - exp(-ash * ds * 2.8);
        colour += shade * (alpha * transmittance);
        transmittance *= 1.0 - alpha;
        if (transmittance < 0.024) break;
    }

    float alpha = 1.0 - transmittance;
    if (alpha < 0.006) discard;
    fragColor = vec4(colour / alpha, alpha * Opacity);
}
