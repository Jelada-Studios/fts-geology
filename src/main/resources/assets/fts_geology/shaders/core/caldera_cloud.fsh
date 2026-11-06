#version 150

in vec3 worldRay;
in vec2 screenUV;
uniform sampler2D SceneDepth;
uniform mat4 InverseProjection;
uniform mat4 ViewToWorld;
uniform vec3 Ignition; // prelude density, flash, seconds since ignition
uniform int Pass; // early sky, terrain light only, late depth-aware composite
uniform vec3 Eye;
uniform vec2 Drift;
uniform vec4 Shape; // rise, front half-widths, upper spread
uniform float PlumeTime;
uniform float Opacity;
uniform float Seed;
uniform float Detail;
uniform float WaveSpeed;
uniform float TerrainGlow;
// The ground's top round the viewer, two bytes a texel: heights over the world floor, blocks.
uniform sampler2D SurfaceMask;
uniform vec3 MaskCorner; // the mask's north-west corner from the vent, blocks; y: the vent's height over the floor
uniform float MaskCell;  // blocks a texel
out vec4 fragColor;

float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise31(vec3 p, out vec3 gradient) {
    vec3 i = floor(p), f = fract(p);
    vec3 df = 6.0 * f * (1.0 - f);
    f = f * f * (3.0 - 2.0 * f);
    vec4 z0 = vec4(hash31(i), hash31(i + vec3(1,0,0)),
                   hash31(i + vec3(0,1,0)), hash31(i + vec3(1,1,0)));
    vec4 z1 = vec4(hash31(i + vec3(0,0,1)), hash31(i + vec3(1,0,1)),
                   hash31(i + vec3(0,1,1)), hash31(i + vec3(1,1,1)));
    vec4 h = mix(z0, z1, f.z);
    vec4 dz = z1 - z0;
    gradient = df * vec3(mix(h.y - h.x, h.w - h.z, f.y),
                         mix(h.z - h.x, h.w - h.y, f.x),
                         mix(mix(dz.x, dz.y, f.x), mix(dz.z, dz.w, f.x), f.y));
    return mix(mix(h.x, h.y, f.x), mix(h.z, h.w, f.x), f.y);
}

float noise31(vec3 p) {
    vec3 unused;
    return noise31(p, unused);
}

// Positive inside. Smooth unions keep the basal surge and rising head in the same ash mass.
float ellipsoid(vec3 p, vec3 radius) {
    return (1.0 - length(p / radius)) * min(radius.x, min(radius.y, radius.z));
}

float unite(float a, float b, float width) {
    float h = max(width - abs(a - b), 0.0) / width;
    return max(a, b) + h * h * width * 0.25;
}

float envelope(vec3 p, float rise, vec3 rootRadius, vec3 headRadius, vec3 groundRadius) {
    float lift = clamp(p.y / (rise + 0.2), 0.0, 1.0);
    vec3 rising = p;
    rising.xz -= Drift * lift * lift * 0.62;
    float root = ellipsoid(rising - vec3(0, rise * 0.38, 0), rootRadius);
    float head = ellipsoid(rising - vec3(0, rise * 0.68, 0), headRadius);
    float ground = ellipsoid(p - vec3(0, 0.13 + rise * 0.045, 0), groundRadius);
    return unite(unite(root, head, 0.56), ground, 0.45);
}

vec3 expandedRadius(vec3 radius) {
    // Cover the noise skirt and the maximum addition from both smooth unions.
    return radius * (1.0 + 0.65 / min(radius.x, min(radius.y, radius.z)));
}

vec3 pointAtDepth(float depth) {
    vec4 view = InverseProjection * vec4(screenUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return (ViewToWorld * vec4(view.xyz / view.w, 0.0)).xyz * 0.001;
}

// How open to the sky a surface is: lit at the ground's top, dark a few blocks under it (caves, overhangs).
// Outside the mask, lit, as before.
float skyOpen(vec3 at) {
    vec3 blocks = at * 1000.0;
    vec2 cell = (blocks.xz - MaskCorner.xz) / MaskCell;
    ivec2 size = textureSize(SurfaceMask, 0);
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= float(size.x) || cell.y >= float(size.y)) return 1.0;
    // The lowest top in the cells round it: a cliff's face is open to the side it drops to; a cave has rock all round.
    float top = 1.0e6;
    for (int i = -1; i <= 1; i++) {
        for (int j = -1; j <= 1; j++) {
            ivec2 c = clamp(ivec2(cell) + ivec2(i, j), ivec2(0), size - 1);
            vec4 t = texelFetch(SurfaceMask, c, 0);
            top = min(top, floor(t.r * 255.0 + 0.5) + 256.0 * floor(t.g * 255.0 + 0.5));
        }
    }
    return smoothstep(-5.0, -2.0, blocks.y + MaskCorner.y - top);
}

// Illuminate visible surfaces using their reconstructed position and facing, with no block edits.
vec4 reflectedLight(vec3 offset) {
    vec3 normal = cross(dFdx(offset), dFdy(offset));
    normal *= inversesqrt(max(1e-24, dot(normal, normal)));
    vec3 toward = vec3(0.0, 0.28, 0.0) - (Eye + offset);
    float distanceSquared = dot(toward, toward);
    float facing = max(0.0, dot(normal, toward * inversesqrt(max(0.01, distanceSquared))));
    float flash = Ignition.y * 0.72;
    float glow = TerrainGlow * 0.56;
    float strength = (flash + glow) * (0.12 + 0.88 * facing) / (1.0 + distanceSquared * 0.048)
            * skyOpen(Eye + offset);
    vec3 colour = mix(vec3(1.0, 0.46, 0.17), vec3(1.0, 0.83, 0.55), flash / max(0.001, flash + glow));
    return vec4(colour, min(strength, 0.78));
}

// The front is one expanding shell. Condensation varies with altitude and humidity
// within the shell, and its thickness trails behind the acoustic radius.
float humidityAt(vec3 p) {
    float humidity = noise31(vec3(p.xz * 1.30, Seed));
    float eddy = noise31(p * 4.6 + vec3(Seed, 0, 7));
    float altitude = p.y + (humidity - 0.5) * 0.68 + (eddy - 0.5) * 0.24;
    float layer = smoothstep(-0.06, 0.21, altitude) * (1.0 - smoothstep(0.40, 1.32, altitude));
    float patches = smoothstep(0.35, 0.77, humidity + (eddy - 0.5) * 0.36);
    return layer * patches;
}

vec2 condensation(vec3 ray, vec3 sourceEye, float begin, float end, float fade) {
    if (end <= begin) return vec2(0.0);
    float t = (begin + end) * 0.5;
    vec3 p = sourceEye + ray * t;
    vec3 spread = ray * (end - begin) * 0.29;
    float density = (humidityAt(p - spread) + humidityAt(p + spread)) * 0.5;
    float path = end - begin;
    float depth = path * 3.7 * density / (1.0 + path * 0.85);
    return vec2(t, (1.0 - exp(-depth)) * fade);
}

vec4 pressureFront(vec3 ray, float terrainDistance, float age) {
    if (age <= 0.0 || age >= 350.0) return vec4(0.0);
    vec3 sourceEye = Eye - vec3(0.0, 0.13, 0.0);
    float centre = -dot(sourceEye, ray);
    vec3 closest = sourceEye + ray * centre;
    float closestSquared = dot(closest, closest);
    float radius = WaveSpeed * age;
    float outer = radius * radius - closestSquared;
    if (outer <= 0.0) return vec4(0.0);
    float chord = sqrt(outer);
    float enter = max(0.0, centre - chord);
    float leave = min(terrainDistance, centre + chord);
    float fade = 0.49 * smoothstep(0.4, 5.0, age) * (1.0 - smoothstep(70.0, 350.0, age));
    float innerRadius = max(0.0, radius - min(0.15, 0.024 + radius * 0.018));
    float inner = innerRadius * innerRadius - closestSquared;
    float gap = sqrt(max(0.0, inner));
    return vec4(condensation(ray, sourceEye, enter, min(leave, centre - gap), fade),
                condensation(ray, sourceEye, max(enter, centre + gap), leave, fade));
}

void main() {
    vec3 ray = normalize(worldRay);
    float terrainDistance = 100.0;
    vec4 surface = vec4(0.0);
    if (Pass != 0) {
        float depth = texture(SceneDepth, screenUV).r;
        vec3 offset = pointAtDepth(min(depth, 0.999999));
        vec4 light = reflectedLight(offset);
        if (depth < 0.999999) {
            terrainDistance = length(offset);
            surface = light;
        }
        if (Pass == 1) {
            if (surface.a <= 0.001) discard;
            fragColor = surface;
            return;
        }
    }
    vec4 mist = pressureFront(ray, terrainDistance, Ignition.z);
    vec3 mistColour = mix(vec3(0.68, 0.72, 0.75), vec3(0.93, 0.76, 0.56), TerrainGlow * 0.65);
    float pixelAngle = max(length(dFdx(ray)), length(dFdy(ray)));

    vec3 source = vec3(0.0, 0.21, 0.0) - Eye;
    float along = dot(source, ray);
    float angularDistance = length(cross(normalize(source + vec3(0.00001)), ray));
    float flare = along > 0.0 && along < terrainDistance
            ? Ignition.y * (0.92 * exp(-angularDistance * angularDistance * 125.0)
                            + 0.46 * exp(-angularDistance * angularDistance * 19.0)) : 0.0;
    float rise = max(Shape.x, 0.06);
    float rootWidth = 0.22 + 0.25 * rise + 0.10 * Shape.y;
    float headWidth = 0.26 + rise * 0.31 + Shape.w * 0.55;
    vec3 rootRadius = vec3(rootWidth, rise * 0.59 + 0.16, rootWidth * 0.94);
    vec3 headRadius = vec3(headWidth, 0.21 + rise * 0.46 + Shape.w * 0.09, headWidth * 0.92);
    vec3 groundRadius = vec3(0.28 + Shape.y, 0.30 + 0.12 * Shape.y, 0.28 + Shape.z);
    vec3 cloudBounds = max(expandedRadius(rootRadius) + vec3(0, rise * 0.38, 0),
                          expandedRadius(headRadius) + vec3(0, rise * 0.68, 0));
    vec3 windBounds = vec3(abs(Drift.x), 0, abs(Drift.y)) * 0.62;
    vec3 bounds = max(cloudBounds + windBounds, expandedRadius(groundRadius) + vec3(0, 0.13 + rise * 0.045, 0));
    vec3 low = vec3(-bounds.x, -0.30, -bounds.z);
    vec3 high = bounds;
    if (Ignition.z < 0.0) {
        low = vec3(-0.35, -0.25, -0.21);
        high = vec3(0.35, 0.78, 0.21);
    }
    vec3 inverse = 1.0 / mix(vec3(0.00001), ray, greaterThan(abs(ray), vec3(0.00001)));
    vec3 a = (low - Eye) * inverse, b = (high - Eye) * inverse;
    vec3 nearSide = min(a, b), farSide = max(a, b);
    float enter = max(0.0, max(nearSide.x, max(nearSide.y, nearSide.z)));
    float exitRay = min(terrainDistance, min(farSide.x, min(farSide.y, farSide.z)));
    int steps = int(mix(72.0, 88.0, Detail));
    float ds = max(0.026, (exitRay - enter) / float(steps));
    vec3 colour = vec3(0);
    float transmittance = 1.0;
    float clock = PlumeTime * 0.63;
    float burst = floor(clock);
    float flash = step(0.24, hash31(vec3(burst, Seed, 19.0))) * exp(-fract(clock) * 32.0);
    vec2 strike = (vec2(hash31(vec3(burst, Seed, 3.0)), hash31(vec3(burst, Seed, 8.0))) - 0.5)
            * (0.2 + rise * 0.55) + Drift * 0.18;
    float strikeY = (0.35 + 0.46 * hash31(vec3(burst, Seed, 2.0))) * rise;
    // A fixed subpixel phase breaks up slice contours without frame-to-frame noise.
    float phase = fract(52.9829189 * fract(dot(
            gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    float samplePhase = 0.5 + (phase - 0.5) * mix(0.18, 0.42, smoothstep(0.045, 0.15, ds));

    float t = enter;
    for (int i = 0; i < steps && t < exitRay; i++) {
        float span = min(ds, exitRay - t);
        float sampleDistance = t + span * samplePhase;
        vec3 p = Eye + ray * sampleDistance;
        // Composite each visible side of the shell in distance order with the ash.
        if (mist.y > 0.0 && mist.x <= sampleDistance) {
            colour += mistColour * (mist.y * transmittance);
            transmittance *= 1.0 - mist.y;
            mist.y = 0.0;
        }
        if (mist.w > 0.0 && mist.z <= sampleDistance) {
            colour += mistColour * (mist.w * transmittance);
            transmittance *= 1.0 - mist.w;
            mist.w = 0.0;
        }
        float shape;
        if (Ignition.z < 0.0) {
            vec3 smoke = p - vec3(0.08 * sin(p.y * 10.0), 0.21 * Ignition.x, 0);
            shape = ellipsoid(smoke, vec3(0.065 + Ignition.x * 0.06, 0.11 + 0.30 * Ignition.x, 0.09));
        } else {
            shape = envelope(p, rise, rootRadius, headRadius, groundRadius);
        }
        t += span;
        if (shape < -0.39) continue;
        // Fold the broad billows before carving them with smaller eddies. Filter only
        // the scales the current screen pixel or ray step cannot resolve.
        vec3 q = p * 2.8 + vec3(Seed, -PlumeTime * 0.16, -Seed * 0.71);
        vec3 slope;
        float coarse = noise31(q, slope);
        vec3 curled = q + 0.84 * (coarse - 0.5) * vec3(0.72, -0.48, 1.0);
        vec3 eddySlope;
        float eddies = noise31(curled * 2.1 + vec3(5, 8, -3), eddySlope);
        float footprint = max(span * 0.55, sampleDistance * pixelAngle);
        vec3 fineSlope;
        float fineWeight = 1.0 - smoothstep(0.041, 0.13, footprint);
        float fine = (noise31(curled * 4.7 - 8.0, fineSlope) - 0.5) * fineWeight;
        float wisps = (noise31(q * 10.1 + vec3(4, -3, 7)) - 0.5)
                * (1.0 - smoothstep(0.014, 0.048, footprint));
        float billows = 0.62 * (coarse - 0.5) + 0.38 * (eddies - 0.5) + 0.25 * fine + 0.12 * wisps;
        float ash = Ignition.z < 0.0
                ? 0.40 * Ignition.x * smoothstep(-0.025, 0.07, shape + billows * 0.18)
                : smoothstep(-0.070, 0.105, shape + billows * 0.98) * smoothstep(-0.39, -0.30, shape);
        if (Ignition.z >= 0.0) {
            float floorHeight = p.y + 0.21 * (coarse - 0.5) + 0.12 * (eddies - 0.5);
            ash *= smoothstep(-0.13, 0.17, floorHeight)
                    * (0.68 + 0.46 * smoothstep(-0.18, 0.22, billows) + fine * 0.24);
        }
        if (ash < 0.008) continue;

        float relief = dot(slope * 0.65 + eddySlope * 0.54 + fineSlope * (0.30 * fineWeight),
                           vec3(0.40, -0.68, -0.31));
        float light = clamp(0.34 + 0.28 * p.y / (rise + 0.4) + relief * 0.38
                            - 0.21 * ash + fine * 0.38 + wisps * 0.17, 0.0, 1.0);
        vec3 shade = mix(vec3(0.059, 0.063, 0.077), vec3(0.67, 0.54, 0.43), light);
        shade += vec3(0.012, 0.026, 0.052) * smoothstep(0.25, 2.8, p.y);
        if (Ignition.z >= 0.0) {
            float heat = exp(-length(p.xz) / (0.56 + Shape.y * 0.26)
                             - max(p.y, 0.0) / (0.34 + rise * 0.30) - Ignition.z / 84.0);
            float exposedHeat = smoothstep(-0.05, 0.19, billows + 0.11 * relief);
            shade += vec3(2.20, 0.54, 0.055) * heat * exposedHeat;
            shade += vec3(2.7, 1.38, 0.34) * (Ignition.y + 0.20 * TerrainGlow)
                    * exp(-length(p - vec3(0, 0.20, 0)) * 2.6);
        }
        if (Ignition.z >= 0.0 && flash > 0.05 && abs(p.y - strikeY) < 0.66) {
            float bend = (noise31(vec3(p.y * 9.0, burst, Seed)) - 0.5) * 0.55;
            vec2 bolt = strike + vec2(bend, bend * 0.35);
            float d = length(p.xz - bolt);
            float branch = length(p.xz - bolt - vec2(0.42, -0.28) * max(p.y - strikeY, 0.0));
            float glow = exp(-7.0 * d) + 2.6 * exp(-26.0 * min(d, branch + 0.035));
            shade += vec3(0.65, 0.74, 1.15) * flash * glow
                    * (1.0 - smoothstep(0.31, 0.66, abs(p.y - strikeY)));
        }
        float alpha = 1.0 - exp(-ash * span * 4.8);
        colour += shade * (alpha * transmittance);
        transmittance *= 1.0 - alpha;
        if (transmittance < 0.015) break;
    }

    float remainingMist = 1.0 - (1.0 - mist.y) * (1.0 - mist.w);
    colour += mistColour * (remainingMist * transmittance);
    transmittance *= 1.0 - remainingMist;
    float glareAlpha = clamp(flare, 0.0, 0.92);
    float alpha = 1.0 - transmittance + surface.a * transmittance;
    colour += surface.rgb * surface.a * transmittance;
    colour = mix(colour, vec3(1.0, 0.80, 0.49), glareAlpha);
    alpha = mix(alpha, 1.0, glareAlpha);
    if (alpha < 0.003) discard;
    fragColor = vec4(colour / alpha, alpha * Opacity);
}
