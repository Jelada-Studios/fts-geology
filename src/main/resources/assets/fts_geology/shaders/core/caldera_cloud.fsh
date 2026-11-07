#version 150

// The caldera preview's ash: one volume in world space, marched per pixel. Distances are in units of 1000 blocks,
// measured from the vent at the ground. What is in it, in the order it comes:
//  - vents opening one after another along the ring fracture, dark columns with fire bursting in them;
//  - the main column, a heap of rounded lobes climbing to Shape.x, lit orange at its foot;
//  - the umbrella, spreading sideways at the level where the column is no lighter than the air (NEUTRAL);
//  - the pyroclastic current, a low wall running out over the ground to the ellipse Shape.yz, glowing at its front,
//    with clouds lofting off it behind the front;
//  - the pressure wave's condensation: flat grey discs at a few heights and a ring of dust on the ground, running out
//    at the speed of sound.
// Light comes from the game's sun (or moon), through the cloud, and from the sky all round.

in vec3 worldRay;
in vec2 screenUV;
uniform sampler2D SceneDepth;
uniform sampler2D SurfaceMask;
uniform sampler3D Noise;
uniform mat4 InverseProjection;
uniform mat4 ViewToWorld;
uniform int Pass;       // 0: the sky pass, whole; 1: after the level, only over terrain; 2: after the level, whole;
                        // 3: only the light and shade the eruption lays on the terrain, at full size
uniform vec3 Eye;       // the camera from the vent
uniform vec2 Drift;     // how far the wind has carried the high cloud
uniform vec4 Shape;     // column top, the current's half-widths x and z, umbrella radius
uniform vec4 Clock;     // seconds since the start, seconds since the main blast, flash, fire
uniform float Opacity;
uniform float Seed;
uniform float Detail;
uniform float WaveSpeed;
uniform float TerrainGlow;
uniform vec3 SunDir;
uniform vec3 SunColor;
uniform vec3 SkyColor;
uniform vec4 VentsA;     // the first two vents, x z each
uniform vec4 VentsB;     // the other two
uniform float Reach;     // how far the game draws its own terrain; past it (Distant Horizons) no depth is known
uniform vec2 Linger;     // how much of the column and of the ground current is left as the eruption wanes
// The ground's top round the viewer, two bytes a texel: heights over the world floor, blocks.
uniform vec3 MaskCorner; // the mask's north-west corner from the vent, blocks; y: the vent's height over the floor
uniform float MaskCell;  // blocks a texel
out vec4 fragColor;

const float NEUTRAL = 2.7;   // the umbrella's level
const float RING = 0.9;      // the ring fracture's radius, where the first vents open
const float BASE = 0.30;     // the main column's radius at the ground
const int VENTS = 4;
const float SIGMA = 140.0;   // ash is opaque: nothing is seen through it    // extinction of the thickest ash, per unit
const vec3 ASH = vec3(0.50, 0.45, 0.41);
const vec3 FIRE = vec3(2.6, 0.85, 0.22);

vec3 sunDir;
float nightness;   // 0 in full daylight, 1 at night: fire shows the more the darker it is
float waveT[4];
float waveA[4];
vec3 waveC[4];

float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float sat(float v) {
    return clamp(v, 0.0, 1.0);
}

float remap(float v, float low, float high) {
    return sat((v - low) / max(high - low, 0.0001));
}

// A round hump over each cell's point from inverted cellular noise (which is a cone): 1 on the point, 0 from
// width cells out.
float dome(float cellular, float width) {
    float d = (1.0 - cellular) / width;
    return sqrt(sat(1.0 - d * d));
}

// Normalised so that light scattered evenly is 1.
float henyey(float cosine, float g) {
    float g2 = g * g;
    return (1.0 - g2) / pow(1.0 + g2 - 2.0 * g * cosine, 1.5);
}

// The ground over the vent near the viewer, from the mask; 0 (the vent's own level) where nothing is known, eased
// to it near the mask's edge so the current shows no step there.
float groundAt(vec2 xz) {
    vec2 cell = (xz * 1000.0 - MaskCorner.xz) / MaskCell;
    ivec2 size = textureSize(SurfaceMask, 0);
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= float(size.x) || cell.y >= float(size.y)) return 0.0;
    vec4 t = texelFetch(SurfaceMask, ivec2(cell), 0);
    float top = floor(t.r * 255.0 + 0.5) + 256.0 * floor(t.g * 255.0 + 0.5);
    if (top < 1.0) return 0.0;
    vec2 edge = min(cell, vec2(size) - cell);
    return clamp((top - MaskCorner.y) / 1000.0, -0.2, 0.5) * smoothstep(0.0, 32.0, min(edge.x, edge.y));
}

// The noise cube read with its texels eased into each other (a smooth step across each texel instead of a straight
// line), so the big lobes, many blocks to a texel, come out round rather than cut into flat faces.
vec4 smoothNoise(vec3 q) {
    vec3 x = q * 64.0 + 0.5;
    vec3 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return texture(Noise, (i + f - 0.5) / 64.0);
}

// The vents along the ring, from the client (CalderaScene), so its bombs fly out of the same places.
vec2 ventAt(int i) {
    return i == 0 ? VentsA.xy : i == 1 ? VentsA.zw : i == 2 ? VentsB.xy : VentsB.zw;
}

float ventAge(int i) {
    return Clock.x - 2.0 - float(i) * 5.5;
}

// Each shape: positive inside, about the distance to its edge; size is how big it is there, for how deep its lobes go.
float ventShape(vec3 p, int i, out float size) {
    size = 0.1;
    float age = ventAge(i);
    if (age <= 0.0) return -10.0;
    // Fast at first, then slower; after the main blast it grows on with it.
    float top = 0.05 + 1.25 * (1.0 - exp(-age / 14.0)) + 0.5 * sat(Clock.y / 90.0);
    float yc = clamp(p.y, 0.0, top);
    vec2 c = ventAt(i) + Drift * pow(yc / 3.5, 2.0) * 0.5;
    float r = (0.05 + 0.09 * yc + 0.12 * smoothstep(top - 0.4, top, yc) + 0.06 * sat(Clock.y / 120.0)) * Linger.x;
    size = r;
    return r - length(vec3(p.x - c.x, (p.y - yc) * 1.25, p.z - c.y));
}

float columnShape(vec3 p, out float size) {
    size = 0.3;
    float top = Shape.x;
    if (top <= 0.0) return -10.0;
    float yc = clamp(p.y, 0.0, top);
    float k = yc / 4.0;
    vec2 c = Drift * k * k * 0.5;
    // A wide head while it climbs, gone into the umbrella once that spreads.
    float head = (1.0 - smoothstep(0.2, 1.2, Shape.w)) * smoothstep(top - 1.0, top, yc) * 0.5;
    float r = (BASE + 0.15 * yc) * (1.0 + head) * Linger.x;
    size = r;
    return r - length(vec3(p.x - c.x, (p.y - yc) * 1.15, p.z - c.y));
}

float umbrellaShape(vec3 p, out float size) {
    size = 0.3;
    float u = Shape.w;
    if (u <= 0.02) return -10.0;
    float rho = length(p.xz - Drift * 0.55);
    float e = rho / u;
    float th = 0.16 + 0.30 * sqrt(max(0.0, 1.0 - e * e)) * min(1.0, u * 1.5);
    float mid = NEUTRAL + 0.15 * (1.0 - min(e, 1.0));
    size = th * 1.4;
    return min(th - abs(p.y - mid), (u - rho) * 0.7);
}

float surgeShape(vec3 p, float ground, out float e, out float size) {
    e = 10.0;
    size = 0.2;
    if (Shape.y <= 0.02 || Linger.y <= 0.02) return -10.0;
    e = length(p.xz / Shape.yz);
    float h = p.y - ground;
    float wall = 0.06 + 0.20 * smoothstep(0.55, 0.97, e) + 0.08 * sat(Shape.y / 2.0);
    // Clouds lofting off the hot current behind its front, round-topped.
    float loft = smoothstep(0.15, 0.85, texture(Noise, vec3(p.xz * 0.3, Seed + 0.5)).r);
    float lofting = 0.55 * loft * smoothstep(0.25, 0.7, e) * (1.0 - smoothstep(0.8, 0.97, e)) * sat(Shape.y / 1.5);
    // Sloping down to nothing at the rim, not a cliff.
    float rim = smoothstep(1.06, 0.82, e);
    wall *= Linger.y * rim;
    lofting *= Linger.y;
    size = wall + lofting * 0.5;
    return min(wall + lofting - h, (1.0 - e) * min(Shape.y, Shape.z) + 0.02);
}

float dust;     // kept for the albedo below; the wave raises no dust in the volume

// All shapes together; lowWeight is how much of it is the current on the ground rather than a column.
float shapeAt(vec3 p, out float e, out float lowWeight, out float ground, out float size) {
    ground = p.y < 0.8 ? groundAt(p.xz) : 0.0;
    float s1, s2;
    float high = columnShape(p, s1);
    float u = umbrellaShape(p, s2);
    size = s1;
    if (u > high) { high = u; size = s2; }
    for (int i = 0; i < VENTS; i++) {
        float v = ventShape(p, i, s2);
        if (v > high) { high = v; size = s2; }
    }
    float low = surgeShape(p, ground, e, s2);
    lowWeight = smoothstep(-0.05, 0.05, low - high);
    if (low > high) size = s2;
    dust = 0.0;
    return max(high, low);
}

// How far out the lobes can push a surface of this size.
float lobeReach(float size) {
    return 0.55 * min(0.6, size * 0.8) + 0.55 * min(0.25, size * 0.8) + 0.06;
}

// The ash's density at p: the shape's surface pushed out into rounded lobes on lobes (cellular noise at three
// sizes, each as deep as the shape is big there), a crisp edge. Quality 0: the shape alone (for the light); 1: and
// the fire; 2: and the smallest lobes, near the eye.
float density(vec3 p, float sd, float size, float e, float lowWeight, float ground, int quality, out float fire,
              out float shell) {
    fire = 0.0;
    shell = sd + lobeReach(size);
    if (sd < -lobeReach(size)) return 0.0;
    // The lobes ride up the columns and out along the ground.
    float age = max(Clock.y, Clock.x * 0.4);
    vec2 outward = p.xz / max(length(p.xz), 0.05);
    vec3 carried = mix(vec3(0.0, 0.030 * age, 0.0), vec3(outward.x, 0.0, outward.y) * 0.010 * age, lowWeight);
    vec3 q = p - carried;
    float big = dome(smoothNoise(q * 0.42 + vec3(Seed, 0.0, Seed * 0.7)).b, 0.7);
    float mid = dome(smoothNoise(q * 1.0 + vec3(0.37, Seed, 0.11)).b, 0.7);
    float s = sd + min(0.6, size * 0.8) * (big - 0.4) + min(0.25, size * 0.8) * (mid - 0.4);
    if (quality >= 2) {
        float small = texture(Noise, q * 1.25 + vec3(0.71, 0.23, Seed)).g;
        s += 0.9 * min(0.1, size * 0.8) * (small - 0.5);
        // Close by, the smallest billows too.
        float least = texture(Noise, q * 3.6 + vec3(0.29, Seed, 0.83)).g;
        s += 0.8 * min(0.035, size * 0.5) * (least - 0.5);
    }
    shell = s;
    float d = smoothstep(0.0, 0.05 + 0.05 * size, s);
    if (quality == 0 || d <= 0.0) return d;

    float swirl = texture(Noise, q * 0.8 + vec3(0.5, Seed, 0.2)).a;
    float pocket = smoothstep(0.5, 0.8, swirl);
    float h = max(p.y - ground, 0.0);
    float foot = exp(-max(p.y, 0.0) / 0.15) * (1.0 - lowWeight);
    // At the current's front, not out past it.
    float front = smoothstep(0.88, 1.0, e) * (1.0 - smoothstep(1.0, 1.08, e)) * exp(-h / 0.025) * lowWeight;
    float ignite = Clock.y > 0.0 ? exp(-Clock.y / 4.5) * exp(-max(p.y, 0.0) / 0.7) : 0.0;
    // By day the current's front is dark ash, its glow seen only as the light goes; the foot's fire likewise less.
    fire = (Clock.w * (foot * 0.75 * pocket * (0.45 + 0.55 * nightness)
            + front * (0.2 + 0.6 * pocket) * (0.12 + 0.88 * nightness)) + 1.4 * ignite) * (1.0 - dust);
    for (int i = 0; i < VENTS; i++) {
        float vage = ventAge(i);
        if (vage <= 0.0) continue;
        vec2 v = ventAt(i);
        // A burst of fire every few seconds, somewhere up the vent's column.
        float clock = vage * 0.35 + hash31(vec3(float(i), Seed, 5.0));
        float burst = exp(-fract(clock) * 5.0);
        float burstY = (0.15 + 0.6 * hash31(vec3(floor(clock), float(i), Seed))) * sat(vage / 10.0);
        float ball = exp(-length(vec3(p.x - v.x, (p.y - burstY) * 0.8, p.z - v.y)) / 0.07);
        float throat = exp(-max(p.y, 0.0) / 0.08) * exp(-length(p.xz - v) / 0.08);
        fire += (0.9 * throat + 1.6 * burst * ball) * smoothstep(0.0, 2.0, vage) * (0.4 + 0.6 * pocket);
    }
    return d;
}

// How much the umbrella overhead keeps off p: of the sun's light along the sun's way, and of the sky's from above.
vec2 underUmbrella(vec3 p) {
    if (Shape.w <= 0.05) return vec2(0.0);
    float base = NEUTRAL - 0.12;
    if (p.y >= base) return vec2(0.0);
    vec2 middle = Drift * 0.55;
    float overhead = 1.0 - smoothstep(Shape.w * 0.8, Shape.w, length(p.xz - middle));
    float sun = 0.0;
    if (sunDir.y > 0.02) {
        vec2 q = p.xz + sunDir.xz * ((base - p.y) / sunDir.y);
        sun = 1.0 - smoothstep(Shape.w * 0.8, Shape.w, length(q - middle));
    }
    float grown = smoothstep(0.0, 0.8, Shape.w);
    return vec2(0.85 * sun, 0.55 * overhead) * grown;
}

// How much ash lies between p and the sun: steps short to long (one long one where little of it will show).
float sunDepth(vec3 p, int steps) {
    float depth = 0.0;
    float along = 0.0;
    float s = steps == 1 ? 0.2 : 0.06;
    for (int k = 0; k < steps; k++) {
        vec3 at = p + sunDir * (along + s * 0.5);
        along += s;
        float e, low, ground, size, fire, shell;
        float sd = shapeAt(at, e, low, ground, size);
        depth += density(at, sd, size, e, low, ground, 0, fire, shell) * s;
        s *= steps == 2 ? 7.0 : 3.2;
    }
    return depth;
}

// The pressure wave's condensation (k 0-2: discs at three heights) and the dust it raises (k 3), each where the ray
// crosses it: distance, opacity and colour, put into the march in distance order.
void waveLayer(int k, vec3 ray, float far, vec3 lit) {
    waveA[k] = 0.0;
    waveT[k] = 1.0e9;
    waveC[k] = vec3(0.0);
    float age = Clock.y;
    float life = k == 3 ? 80.0 : 55.0;
    if (age <= 0.2 || age >= life) return;
    float rw = WaveSpeed * age;
    float w = 0.05 + 0.08 * rw;
    float level = k == 0 ? 0.32 : k == 1 ? 1.0 : k == 2 ? 1.85 : 0.0;
    float th = k == 3 ? 0.035 + 0.04 * exp(-age / 20.0) : 0.03 + 0.012 * float(k);
    float lo = k == 3 ? -0.05 : level - th, hi = level + th;
    float ta, tb;
    if (abs(ray.y) < 1.0e-5) {
        if (Eye.y < lo || Eye.y > hi) return;
        ta = 0.0;
        tb = far;
    } else {
        float t1 = (lo - Eye.y) / ray.y, t2 = (hi - Eye.y) / ray.y;
        ta = max(min(t1, t2), 0.0);
        tb = min(max(t1, t2), far);
    }
    // Only within the wave's reach.
    float reach = rw + 2.0 * w;
    float a = dot(ray.xz, ray.xz), b = dot(Eye.xz, ray.xz), c = dot(Eye.xz, Eye.xz) - reach * reach;
    float disc = b * b - a * c;
    if (a < 1.0e-8 || disc <= 0.0) {
        if (c > 0.0) return;
    } else {
        float root = sqrt(disc);
        ta = max(ta, (-b - root) / a);
        tb = min(tb, (-b + root) / a);
    }
    if (tb <= ta) return;
    float depth = 0.0;
    for (int j = 0; j < 6; j++) {
        vec3 x = Eye + ray * mix(ta, tb, (float(j) + 0.5) / 6.0);
        float behind = rw - length(x.xz);
        float band = exp(-behind * behind / (w * w)) + (behind > 0.0 ? 0.35 * exp(-behind / (3.0 * w)) : 0.0);
        float across = k == 3 ? 1.0 - sat(x.y / th) : 1.0 - pow(sat(abs(x.y - level) / th), 2.0);
        float patches = smoothstep(0.25, 0.75, texture(Noise, vec3(x.xz * 1.1, 0.2 * float(k) + Seed)).r);
        depth += band * across * mix(0.2, 1.0, patches);
    }
    depth *= (tb - ta) / 6.0 * (k == 3 ? 10.0 : 16.0);
    float fade = smoothstep(0.2, 2.5, age) * (1.0 - smoothstep(life * 0.45, life, age));
    waveA[k] = (1.0 - exp(-depth)) * fade * (k == 3 ? 0.7 : 0.5);
    waveT[k] = (ta + tb) * 0.5;
    // Grey, lit like a thin cloud; never pure white.
    waveC[k] = k == 3 ? vec3(0.62, 0.53, 0.42) * lit : vec3(0.60, 0.62, 0.65) * min(lit, vec3(1.1));
}

vec3 pointAtDepth(float depth) {
    vec4 view = InverseProjection * vec4(screenUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return (ViewToWorld * vec4(view.xyz / view.w, 0.0)).xyz * 0.001;
}

// How open to the sky a surface is: lit at the ground's top, dark a few blocks under it (caves, overhangs).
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

// What the eruption does to the terrain seen at offset from the eye: the flash and the fire light it, the umbrella
// shades it. Returned as a colour and the share of it laid over the terrain.
vec4 groundLight(vec3 offset) {
    vec3 at = Eye + offset;
    vec3 toward = vec3(0.0, 0.28, 0.0) - at;
    float distanceSquared = dot(toward, toward);
    float flash = Clock.z * 0.72;
    float glow = TerrainGlow * 0.62 * (1.0 - 0.6 * sat(dot(SunColor, vec3(0.33))));
    // The same whichever way the eye looks: by distance from the vent and whether the ground is open to the sky.
    float lit = min(0.78, (flash + glow) * 0.6 / (1.0 + distanceSquared * 0.012) * skyOpen(at));
    vec3 colour = mix(vec3(1.0, 0.46, 0.17), vec3(1.0, 0.83, 0.55), flash / max(0.001, flash + glow));
    float shade = 0.0;
    if (Shape.w > 0.05 && sunDir.y > 0.05) {
        vec2 under = at.xz + sunDir.xz * ((NEUTRAL - at.y) / sunDir.y) - Drift * 0.55;
        shade = 0.4 * (1.0 - smoothstep(Shape.w * 0.85, Shape.w, length(under))) * smoothstep(0.0, 0.6, Shape.w);
        // Faded out before the edge of the game's own terrain, where far terrain drawn by others gets none.
        shade *= 1.0 - smoothstep(0.6 * Reach, Reach, length(offset));
    }
    float alpha = 1.0 - (1.0 - shade) * (1.0 - lit);
    return vec4(alpha > 0.0 ? colour * lit / alpha : vec3(0.0), alpha);
}

void main() {
    sunDir = normalize(SunDir);
    nightness = 1.0 - sat(dot(SunColor, vec3(0.33)) * 1.6);
    vec3 ray = normalize(worldRay);
    float far = 60.0;
    if (Pass == 3) {
        // At the screen's own size, apart from the half-size ash: in that its derivatives and edges came out in rows.
        float depth = texture(SceneDepth, screenUV).r;
        vec4 light = groundLight(pointAtDepth(min(depth, 0.999999)));
        if (depth >= 0.999999 || light.a < 0.002) discard;
        fragColor = vec4(light.rgb * light.a, light.a) * Opacity;
        return;
    }
    if (Pass != 0) {
        float depth = texture(SceneDepth, screenUV).r;
        if (depth < 0.999999) {
            far = length(pointAtDepth(depth));
        } else if (Pass == 1) {
            discard;    // the sky pass drew it
        }
    }

    vec3 lit = vec3(dot(SkyColor, vec3(0.3333))) * 0.75 + SunColor * 0.4;
    for (int k = 0; k < 3; k++) waveLayer(k, ray, far, lit);
    waveA[3] = 0.0;
    waveT[3] = 1.0e9;

    // The box everything stands in.
    float drift = length(Drift);
    float top = max(max(Shape.x, Shape.w > 0.02 ? NEUTRAL + 0.6 : 0.0), 2.3) + 0.7;
    float reach = max(max(Shape.w + drift * 0.55, max(Shape.y, Shape.z)), RING * 1.15 + 0.5);
    reach = max(reach, (BASE + 0.15 * Shape.x) * 1.5 + drift * 0.5) + 0.1;
    vec3 low = vec3(-reach, -0.3, -reach), high = vec3(reach, top, reach);
    vec3 inverse = 1.0 / mix(vec3(0.00001), ray, greaterThan(abs(ray), vec3(0.00001)));
    vec3 a = (low - Eye) * inverse, b = (high - Eye) * inverse;
    vec3 nearSide = min(a, b), farSide = max(a, b);
    float enter = max(0.0, max(nearSide.x, max(nearSide.y, nearSide.z)));
    float leave = min(far, min(farSide.x, min(farSide.y, farSide.z)));
    // Under the ground there is nothing to see, and the sky pass has no terrain depth to stop it: stop at a level a
    // little under the vent's.
    if (ray.y < -0.0005) leave = min(leave, (-0.04 - Eye.y) / ray.y);

    float cosine = dot(ray, sunDir);
    float phase = 0.6 * henyey(cosine, 0.45) + 0.4 * henyey(cosine, -0.2);
    // A fixed subpixel phase breaks up slice contours without frame-to-frame noise.
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    // Lightning in the column: a bolt now and then, somewhere up it.
    float strikeClock = Clock.x * 0.63;
    float strikeBurst = floor(strikeClock);
    float bolt = Clock.y > 8.0
            ? step(0.3, hash31(vec3(strikeBurst, Seed, 19.0))) * exp(-fract(strikeClock) * 30.0) : 0.0;
    vec2 strike = (vec2(hash31(vec3(strikeBurst, Seed, 3.0)), hash31(vec3(strikeBurst, Seed, 8.0))) - 0.5)
            * (0.4 + Shape.x * 0.3);
    float strikeY = (0.4 + 0.5 * hash31(vec3(strikeBurst, Seed, 2.0))) * max(Shape.x, 0.5);

    vec3 colour = vec3(0.0);
    float transmittance = 1.0;
    float t = enter;
    float outside = enter;   // the last distance found empty, or -1 once inside
    for (int i = 0; i < 128 && t < leave; i++) {
        vec3 p = Eye + ray * t;
        float e, lowWeight, groundY, size;
        float sd = shapeAt(p, e, lowWeight, groundY, size);
        // Empty air: stride on by about the distance to the nearest lobe.
        float reachOut = lobeReach(size);
        if (sd < -reachOut - 0.02) {
            t += max((-sd - reachOut) * 0.7, 0.008);
            outside = t;
            continue;
        }
        // Fine close by, where a slice of a dense cloud would show as a flat sheet; coarser far off.
        float stride = clamp(0.002 + t * 0.0055, 0.004, 0.07) * mix(1.6, 1.0, Detail);
        float at = t + stride * jitter;
        p = Eye + ray * at;
        sd = shapeAt(p, e, lowWeight, groundY, size);
        for (int k = 0; k < 4; k++) {
            if (waveA[k] > 0.0 && waveT[k] <= at) {
                colour += waveC[k] * waveA[k] * transmittance;
                transmittance *= 1.0 - waveA[k];
                waveA[k] = 0.0;
            }
        }
        float fire, shell;
        int quality = at < 4.0 ? 2 : 1;
        float d = density(p, sd, size, e, lowWeight, groundY, quality, fire, shell);
        if (d <= 0.0) {
            // In the lobes' reach but outside them: on by about the distance to their surface.
            outside = at;
            t += -shell > 3.0 * stride ? -shell * 0.6 : stride;
            continue;
        }
        if (outside >= 0.0) {
            // Just in from outside: the surface lies between the last empty sample and this one. Found by halving, so
            // an opaque cloud's edge is where it is and not where a step happened to land (which drew it in rings).
            float lo = outside, hi = at;
            for (int b = 0; b < 4; b++) {
                float mid = 0.5 * (lo + hi);
                vec3 q = Eye + ray * mid;
                float e2, w2, g2, s2, f2, sh2;
                float sd2 = shapeAt(q, e2, w2, g2, s2);
                if (density(q, sd2, s2, e2, w2, g2, quality, f2, sh2) > 0.0) hi = mid;
                else lo = mid;
            }
            at = hi;
            p = Eye + ray * at;
            sd = shapeAt(p, e, lowWeight, groundY, size);
            d = max(density(p, sd, size, e, lowWeight, groundY, quality, fire, shell), 0.02);
            outside = -1.0;
        }
        if (d > 0.01) {
            float depth = sunDepth(p, transmittance > 0.35 ? 2 : 1);
            vec2 shaded = underUmbrella(p);
            // The light through the ash keeps its own, softer extinction: thick enough to shade, not to blacken.
            float sun = (exp(-depth * 36.0) + 0.32 * exp(-depth * 5.2)) * (1.0 - shaded.x);
            float powder = 1.0 - 0.45 * exp(-d * 3.0);
            vec3 sky = mix(SkyColor, vec3(dot(SkyColor, vec3(0.3333))), 0.5);
            vec3 ambient = sky * (0.34 + 0.5 * sat(0.25 + 0.25 * p.y)) * (1.0 - shaded.y) + vec3(0.045, 0.042, 0.04);
            vec3 albedo = mix(ASH * mix(1.0, 1.25, smoothstep(2.4, 3.6, p.y)), vec3(0.55, 0.48, 0.40), dust);
            vec3 c = albedo * (SunColor * sun * phase * powder + ambient) + FIRE * fire;
            // Lit from below by the fire at the foot.
            c += vec3(1.0, 0.42, 0.14) * Clock.w * 0.35 * exp(-max(p.y, 0.0) / 0.8) * albedo;
            if (bolt > 0.05 && abs(p.y - strikeY) < 0.7) {
                float bend = (hash31(vec3(floor(p.y * 9.0), strikeBurst, Seed)) - 0.5) * 0.12;
                float off = length(p.xz - strike - vec2(bend, bend * 0.4));
                c += vec3(0.65, 0.74, 1.15) * bolt * (exp(-7.0 * off) + 2.6 * exp(-30.0 * off))
                        * (1.0 - smoothstep(0.3, 0.7, abs(p.y - strikeY)));
            }
            // Air between: far cloud fades into the sky's colour.
            c = mix(c, SkyColor * 1.05 + 0.03, 1.0 - exp(-at * 0.06));
            float alpha = 1.0 - exp(-d * SIGMA * stride);
            colour += c * alpha * transmittance;
            transmittance *= 1.0 - alpha;
            if (transmittance < 0.02) break;
        }
        t += stride;
    }
    for (int k = 0; k < 4; k++) {
        if (waveA[k] > 0.0 && waveT[k] < far) {
            colour += waveC[k] * waveA[k] * transmittance;
            transmittance *= 1.0 - waveA[k];
        }
    }

    // The flash: a glare at the vent, and close by a white-out of the whole view.
    vec3 toVent = vec3(0.0, 0.15, 0.0) - Eye;
    float along = dot(toVent, ray);
    float off = length(cross(normalize(toVent + vec3(0.00001)), ray));
    float glare = along > 0.0 && along < far
            ? Clock.z * (0.9 * exp(-off * off * 120.0) + 0.45 * exp(-off * off * 15.0)) : 0.0;
    float white = Clock.z * Clock.z * (1.0 - smoothstep(3.0, 14.0, length(Eye))) * 0.95;
    // Away from daylight the air round the vent's foot glows with the fire: a red haze over it, wide and low.
    float dark = 1.0 - sat(dot(SunColor, vec3(0.33)) * 1.6);

    if (along > 0.0 && along < far + 0.3 && Clock.w > 0.0) {
        vec3 foot = vec3(0.0, 0.03, 0.0) - Eye;
        float offFoot = length(cross(normalize(foot + vec3(0.00001)), ray));
        float near = 1.0 / (1.0 + length(foot) * 0.25);
        float core = Clock.w * near * (0.7 * exp(-offFoot * offFoot * 30000.0)
                + 0.12 * dark * exp(-offFoot * offFoot * 2500.0));
        colour += vec3(1.0, 0.72, 0.38) * core * transmittance;
        transmittance *= 1.0 - 0.5 * sat(core);
    }
    float over = sat(max(glare, white));
    float alpha = 1.0 - transmittance;
    colour = mix(colour, vec3(1.0, 0.95, 0.86), over);
    alpha = mix(alpha, 1.0, over);
    // Into the half-size target, colour already multiplied by opacity.
    fragColor = vec4(colour, alpha) * Opacity;
}
