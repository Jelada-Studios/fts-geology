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
//
// A conditional (a ? b : c) is never held in grouping parentheses here: it gets a name of its own first. Veil's GLSL
// processor (it rewrites every core shader where PMWeather is installed) prints such a conditional back without its
// parentheses, so t + (c ? a : b) came out as (t + c ? a : b): the march stepped back to the eye and never reached
// the column, and the pressure waves stood at full strength. ShaderSourceTest keeps the rule.
// The lobes move with the ash: up and a little out along the columns, out from the middle through the umbrella, out
// over the ground in the current. Each layer of lobes is read twice from the noise, carried along that flow by two
// clocks half a cycle apart, and the two are faded into each other, each reset to a new place in the noise while it is
// unseen: so the lobes roll, swell and sink as they go instead of sliding over the cloud as one printed sheet, and
// nothing is carried from one frame to the next.

in vec3 worldRay;
in vec2 screenUV;
uniform sampler2D SceneDepth;
uniform sampler2D SurfaceMask;
uniform sampler2D DhDepth;     // Distant Horizons' far terrain's depth (the late passes), when DhDepthParams.x is 1
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform float FarTerrain;      // 1 where Distant Horizons draws terrain past the game's own, 0 where only fog and sky are
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)
uniform sampler2D CoarseMask;  // the ground some six kilometres round the vent, coarsely, centred on it
uniform sampler3D Noise;
uniform sampler3D DetailNoise;   // the finest billows, for the lobes' edges (CloudNoise.buildDetail)
uniform mat4 InverseProjection;
uniform mat4 ViewToWorld;
uniform int Pass;       // 0: the sky pass, whole; 1: after the level, only over terrain; 2: after the level, whole;
                        // 3: only the light and shade the eruption lays on the terrain, at full size; 4: of that
                        // only a stroke of lightning's light (under a shader pack)
uniform vec3 Eye;       // the camera from the vent
uniform vec2 Drift;     // how far the wind has carried the high cloud
uniform vec4 Shape;     // column top, the current's half-widths x and z, umbrella radius
uniform vec4 Clock;     // seconds since the start, seconds since the main blast, flash, fire
uniform float Opacity;
uniform float Seed;
uniform float Detail;
uniform vec2 RayScale;   // the tangents of half the view's width and height
// The player's quality (ClientCalderaPreview.Quality): the steps' length against MEDIUM's, the light's steps for the
// front samples, how far off (units) the smallest lobes and finest billows are drawn, the cube's level for the lobes;
// and the most steps of the march, and the halvings that find a surface.
uniform vec4 Quality;
uniform vec2 QualitySteps;
uniform float WaveFront;   // how far the pressure wave has run (CalderaTimeline.waveFront)
uniform float WaveBoost;   // 1 under a shader pack (bright rings fading as they spread), 0 the old grey ones
uniform float TerrainGlow;
uniform float AshDark;  // how far the light map has already taken the daylight down under the ash (ClientAshSky)
uniform vec3 SunDir;
uniform vec3 SunColor;
uniform vec3 SkyColor;
uniform vec4 VentsA;     // the first two vents, x z each
uniform vec4 VentsB;     // the other two
uniform float Reach;     // how far the game draws its own terrain; past it (Distant Horizons) no depth is known
uniform vec2 CurrentTurn; // the current's turn with its caldera: cos, sin (CalderaFallout.inCurrent)
uniform vec2 Linger;
uniform float UnitBlocks;  // blocks to a unit: 1000 for the caldera, fewer for a smaller eruption (EruptionProfile)
uniform float VentDelay;   // seconds more before the ring's vents open: none for a caldera, never for a Plinian eruption
// The main column's own look (EruptionProfile): how far under the origin its vent stands now (units; a Plinian summit
// blown from round it in the main blast), its radius at the vent (units), how high its narrow gas-thrust jet climbs
// before it widens as a convecting column (units; 0 for none: the caldera's), how much finer its billows are in the
// unit than the caldera's, and how far past the terrain the vent's glow may lie and still show (units).
uniform float VentDrop;
uniform float ColumnBase;
uniform float JetTop;
uniform vec4 Strike;       // the stroke of lightning standing now: its place from the vent, and how bright (0: none)
uniform vec2 Bolt;         // which turn of the lightning's clock this is, and how far through it (CalderaLightning)
uniform float LobeScale;
uniform float GlowSlack;
// The lowest the ground under the cloud is taken to lie, units under the vent: the caldera's 200 blocks; a summit's
// down to the lowest land the coarse mask knows round it, so its current runs down the mountain to the valleys.
uniform float GroundLow;     // how much of the column and of the ground current is left as the eruption wanes
// The ground's top round the viewer, two bytes a texel: heights over the world floor, blocks.
uniform vec3 MaskCorner; // the mask's north-west corner from the vent, blocks; y: the vent's height over the floor
uniform float MaskCell;  // blocks a texel
uniform float CoarseCell; // blocks a texel of the coarse mask
uniform vec2 HalfSize;   // the ash's own picture, pixels; the scene's depth is read at the same texel the blit reads
// The game's fog as it lay on the terrain this frame (or the last): its colour, and where it starts and ends, blocks.
// CloudFogEnd 0: not known yet. Not named FogColor, FogStart, FogEnd: the game fills uniforms of those names itself at
// every draw, with the fog of that moment (and a four-float colour).
uniform vec3 CloudFogColor;
uniform float CloudFogStart;
uniform float CloudFogEnd;
// The weather's air round the cloud (WeatherHaze, under PMWeather only). AirFit: x 0 off (nothing of this, the colour
// exactly as before), 1 the picture round it, 2 the haze colour under a shader pack; y how far off, blocks, the cloud has
// taken most of that air, z the most it takes (times the player's strength), w how much of it all is held back for
// this view (1 - WeatherHaze.gate: within 400 blocks of the vent, or from inside the ash, all of it). With x 1,
// SceneKey is the picture as it stood before this cloud, PMWeather's clouds, rain and grey already on it, a quarter of
// the screen across with its smaller levels (keepSceneKey). With x 2 no picture is read: under a shader pack the target
// the cloud is drawn into is the pack's own, before its lighting, fog and grading, so the cloud is taken toward the
// haze colour (as the far cloud's own haze is) instead, AirTone.z of its hue taken out (the fog colour is too blue for
// ash seen through haze, and the pack adds its own blue to far things after), and the cloud greyed by AirTone.y of its
// share; the pack then grades it with the land round it. Either air is taken at AirTone.x of its brightness, so the ash
// stays darker than its air. AirTone.y and .z are 0 without a pack.
uniform sampler2D SceneKey;
uniform vec4 AirFit;
uniform vec3 AirTone;
out vec4 fragColor;

const float NEUTRAL = 2.7;   // the umbrella's level
const float RING = 0.9;      // the ring fracture's radius, where the first vents open
const float BASE = 0.30;     // the main column's radius at the ground
const int VENTS = 4;
const float SIGMA = 140.0;   // ash is opaque: nothing is seen through it    // extinction of the thickest ash, per unit
const vec3 FIRE = vec3(2.6, 0.85, 0.22);
// A turn of the noise's axes (orthonormal), for the middle lobes: so the cube's repeats do not line up with the big
// lobes' repeats along the world's axes, and the two layers never fall into one grid.
const mat3 TURN = mat3(0.00, 0.80, 0.60, -0.80, 0.36, -0.48, -0.60, -0.48, 0.64);

vec3 sunDir;
float nightness;   // 0 in full daylight, 1 at night: fire shows the more the darker it is
float waveT[4];
float waveA[4];
vec3 waveC[4];
// Left by the last shapeAt: how much of the point is the umbrella, and how much a ring vent's column; and by the last
// umbrellaShape, how far down the umbrella's lower half the point sits (0 at its middle level or above, 1 at its foot).
float shapeUmbrella;
float shapeVent;
float umbrellaUnder;
// And how far out to the umbrella's rim the point sits by its outline (1 on the rim, 10 with no umbrella), for the
// thinning of the ash at the rim's outermost edge (density).
float umbrellaEdge;
// Half the width of the box the march stands in (main), units: the ash fades out a little inside its faces (density),
// so where the box cuts a cloud there is no hard straight line.
float boxReach = 1.0e9;
// Left by the last density: how far out on its lobes the point sits, 1 on a lobe's crown, about 0.4 deep in the crease
// between lobes, where less of the sky reaches it.
float lobeOpen;

// The flow's clocks, one a layer of lobes (CloudFlow, worked out once a frame): the weight of the first of the layer's
// two reads (0 or 1 for most of the cycle, between them only while one fades into the other, so most of the time a
// layer is read once); how far, seconds, each read has been carried along the flow; and the first read's cycle count,
// for where in the noise each read lies this cycle (a new place each time it starts again unseen). Uniforms and not
// worked out here: kept for the whole march, sixteen values a pixel took room the march needed, and it ran slower.
uniform vec4 FlowBig;
uniform vec4 FlowMid;
uniform vec4 FlowSmall;
uniform vec4 FlowFine;
// The middle of each layer's values, which a fade between two reads keeps (CloudNoise's own means): the big and the
// middle lobes as domes (dome of the blue, width 0.7), the small puffs (green), the swirl (alpha), the detail cube.
const float LOBE_MEAN = 0.55;
const float PUFF_MEAN = 0.48;
const float SWIRL_MEAN = 0.5;
const float DETAIL_MEAN = 0.478;
// Texels a side of the noise cube's first level (CloudNoise.SIZE).
const float CUBE = 128.0;
// How wide a pixel is, units, where the march's sample lies: for the levels the fine layers are read at.
float footprint;
// The flow where the march's sample lies, worked out once for it and used by its steps to the sun and its halvings
// too: the flow changes over kilometres, those steps lie within a few hundred blocks.
vec3 flowNow;
// How far the lobes' pattern is pushed aside where the march's sample lies, units; worked out once for it, as the
// flow is. The big and the middle lobes are read from a cube that holds four of them a side and repeats: under an
// umbrella some kilometres across the same four lobes stood in rows to the horizon, every 400 blocks and every 175.
// Pushed aside by a slow field of its own (the cube's smooth noise read at a kilometre's scale), each stretch of the
// cloud reads another part of the cube, and the lobes come out wider here and narrower there.
vec3 warpNow;

// The push at p (warpNow): two of the cube's smooth values, read coarsely where the reads lie close together.
vec3 warpAt(vec3 p) {
    vec4 n = textureLod(Noise, p * (0.036 * LobeScale) + vec3(Seed * 3.1, Seed * 1.7, Seed * 2.3), 2.0);
    vec2 w = vec2(n.a, n.r) - 0.5;
    return vec3(w.x, 0.5 * (w.x - w.y), w.y) * (2.0 / LobeScale);
}

vec4 flowClock(int k) {
    return k == 0 ? FlowBig : k == 1 ? FlowMid : k == 2 ? FlowSmall : FlowFine;
}

// Where in the noise a read lies in its cycle n (the first read's cycles even, the second's odd).
vec3 flowJump(int k, float n) {
    return fract(vec3(0.6180, 0.4142, 0.7321) * n + float(k) * 0.29 + Seed);
}

// Where in the cube layer k's first read (which 0) or second (1) lies, q carried by move a second: the second's cycle
// count is one on from the first's once the first has run half its cycle.
vec3 flowPlace(int k, vec4 c, vec3 q, vec3 move, int which) {
    if (which == 0) return q - move * c.y + flowJump(k, 2.0 * c.w);
    return q - move * c.z + flowJump(k, 2.0 * (c.w + step(0.0, c.y)) + 1.0);
}

// Two reads faded into each other, the spread of their values kept: a plain blend of two unrelated patterns is
// flatter than either at the middle of the fade, and the lobes shrank there and swelled back each cycle.
float crossfade(float a, float b, float w, float mean) {
    float v = 1.0 - w;
    return mean + (w * (a - mean) + v * (b - mean)) * inversesqrt(w * w + v * v);
}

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

// The lesser of a and b, rounded where they come within k of each other (a polynomial smooth minimum): never more than
// min(a, b), so a shape's distance stays on the safe side for the march's strides.
float smoothMin(float a, float b, float k) {
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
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
float maskTop(sampler2D m, ivec2 c) {
    vec4 t = texelFetch(m, c, 0);
    return floor(t.r * 255.0 + 0.5) + 256.0 * floor(t.g * 255.0 + 0.5);
}

// The ground from the coarse mask, blended between its texels; -1 where it knows none.
float coarseTop(vec2 blocks) {
    ivec2 size = textureSize(CoarseMask, 0);
    vec2 g = blocks / CoarseCell + vec2(size) * 0.5 - 0.5;
    if (g.x < 0.0 || g.y < 0.0 || g.x > float(size.x) - 1.001 || g.y > float(size.y) - 1.001) return -1.0;
    ivec2 i = ivec2(floor(g));
    vec2 f = g - vec2(i);
    float a = maskTop(CoarseMask, i), b = maskTop(CoarseMask, i + ivec2(1, 0));
    float c = maskTop(CoarseMask, i + ivec2(0, 1)), d = maskTop(CoarseMask, i + ivec2(1, 1));
    if (min(min(a, b), min(c, d)) < 1.0) return -1.0;
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float groundAt(vec2 xz) {
    vec2 blocks = xz * UnitBlocks;
    // Far out, the coarse ground (or none known: the vent's height).
    float far = coarseTop(blocks);
    // None known: the vent's level for the caldera; for a summit's eruption the low land round it, not the summit's.
    float unknown = UnitBlocks > 999.0 ? 0.0 : GroundLow;
    float coarse = far < 0.0 ? unknown
            : clamp((far - MaskCorner.y) / UnitBlocks, GroundLow, 500.0 / UnitBlocks);
    vec2 cell = (blocks - MaskCorner.xz) / MaskCell;
    ivec2 size = textureSize(SurfaceMask, 0);
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= float(size.x) || cell.y >= float(size.y)) return coarse;
    float top = maskTop(SurfaceMask, ivec2(cell));
    if (top < 1.0) return coarse;
    // The ground itself, under any canopy of leaves (the mask's blue: how far the leaves stand over it), so the current
    // runs over the forest floor and through the trees, not on their crowns.
    top -= floor(texelFetch(SurfaceMask, ivec2(cell), 0).b * 255.0 + 0.5);
    vec2 edge = min(cell, vec2(size) - cell);
    // The near mask's own ground, eased into the coarse one towards its edge.
    return mix(coarse, clamp((top - MaskCorner.y) / UnitBlocks, GroundLow, 500.0 / UnitBlocks),
            smoothstep(0.0, 32.0, min(edge.x, edge.y)));
}

// The noise cube read with its texels eased into each other (a smooth step across each texel instead of a straight
// line), so the big lobes, many blocks to a texel, come out round rather than cut into flat faces. From the quality's
// level of the cube; read at a level named, as every read of the cubes is: inside the march the screen's own measure
// of how far apart neighbouring pixels read is not to be had.
vec4 smoothNoise(vec3 q, float level) {
    float size = CUBE * exp2(-level);
    vec3 x = q * size + 0.5;
    vec3 i = floor(x), f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return textureLod(Noise, (i + f - 0.5) / size, level);
}

// The level of the cube the lobes are read from: the quality's (Quality.w), and for the light's steps at least the
// cube at half its size, which holds the same lobes a little softened and is read with less of the card's memory.
float lobeLevel(int quality) {
    return quality <= 0 ? max(Quality.w, 1.0) : Quality.w;
}

// The level of a cube to read so that a texel is about a pixel wide: frequency is the cube's repeats a unit, texels
// its size. Far off, the small layers are read already blended, not picked out a texel here and there.
float levelFor(float frequency, float texels) {
    return max(log2(max(footprint * frequency * texels, 1.0)), 0.0);
}

// One layer of round lobes (the cube's blue as domes), carried along the flow: q is where in the cube the point lies,
// move how far in the cube the flow carries it in a second. While one read alone is seen, it alone is read.
float flowLobes(int k, vec3 q, vec3 move, float level) {
    vec4 c = flowClock(k);
    if (c.x >= 1.0) return dome(smoothNoise(flowPlace(k, c, q, move, 0), level).b, 0.7);
    float b = dome(smoothNoise(flowPlace(k, c, q, move, 1), level).b, 0.7);
    if (c.x <= 0.0) return b;
    return crossfade(dome(smoothNoise(flowPlace(k, c, q, move, 0), level).b, 0.7), b, c.x, LOBE_MEAN);
}

// The cube's small puffs (green) or its swirl (alpha, channel 3), carried along the flow, at a level of the cube.
float flowChannel(int k, vec3 q, vec3 move, float level, int channel, float mean) {
    vec4 c = flowClock(k);
    vec4 n = textureLod(Noise, flowPlace(k, c, q, move, c.x >= 1.0 ? 0 : 1), level);
    float b = channel == 3 ? n.a : n.g;
    if (c.x >= 1.0 || c.x <= 0.0) return b;
    n = textureLod(Noise, flowPlace(k, c, q, move, 0), level);
    return crossfade(channel == 3 ? n.a : n.g, b, c.x, mean);
}

// The detail cube's billows, carried along the flow.
float flowDetail(int k, vec3 q, vec3 move, float level) {
    vec4 c = flowClock(k);
    float b = textureLod(DetailNoise, flowPlace(k, c, q, move, c.x >= 1.0 ? 0 : 1), level).r;
    if (c.x >= 1.0 || c.x <= 0.0) return b;
    return crossfade(textureLod(DetailNoise, flowPlace(k, c, q, move, 0), level).r, b, c.x, DETAIL_MEAN);
}

// The vents along the ring, from the client (CalderaScene), so its bombs fly out of the same places.
vec2 ventAt(int i) {
    return i == 0 ? VentsA.xy : i == 1 ? VentsA.zw : i == 2 ? VentsB.xy : VentsB.zw;
}

// Seconds since vent i opened: twenty seconds after the main blast and twelve between them (CalderaScene.ventOpens).
float ventAge(int i) {
    return Clock.y - 20.0 - VentDelay - float(i) * 12.0;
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
    // From the vent, wherever it stands now (down in a blown summit's bowl), to the top.
    float yc = clamp(p.y, -VentDrop, top);
    float k = max(yc, 0.0) / 4.0;
    vec2 c = Drift * k * k * 0.5;
    // A wide head while it climbs, gone into the umbrella once that spreads.
    float head = (1.0 - smoothstep(0.2, 1.2, Shape.w)) * smoothstep(top - 1.0, top, yc) * 0.5;
    // Over the vent: a narrow jet first, if it has one, widening by three fifths up to its top; then the convecting
    // column widening steadily (the caldera's: no jet, BASE + 0.15 a unit up).
    float h = yc + VentDrop;
    // A jet has no head: the head is the convecting column's. While a summit's column was still no taller than its
    // jet the head took in all of it, and the first smoke stood over the summit as a ball three times the crater's
    // width instead of coming up out of the crater.
    if (JetTop > 0.0) head *= smoothstep(JetTop, JetTop + 1.0, h);
    float jet = JetTop > 0.0 ? ColumnBase * 0.6 * min(h, JetTop) / JetTop : 0.0;
    float r = (ColumnBase + jet + 0.15 * max(h - JetTop, 0.0)) * (1.0 + head) * Linger.x;
    size = r;
    // And its lobes are small ones, a third as deep as the column's over it: a gas thrust, not a billowing cloud.
    if (JetTop > 0.0) size = r * mix(0.35, 1.0, smoothstep(0.6 * JetTop, 1.4 * JetTop, h));
    float d = r - length(vec3(p.x - c.x, (p.y - yc) * 1.15, p.z - c.y));
    // A jet stands on its crater's floor: flat there, not a round cap hanging under the vent.
    if (JetTop > 0.0) d = min(d, p.y + VentDrop);
    return d;
}

// How far a place lies from the umbrella's middle as the umbrella's own outline counts it: Shape.w at its rim. The
// umbrella was a disc, as round as a plate whatever blew. The wind draws it out: further downwind, less far upwind and a
// little narrower across, the more the further the wind has carried it against its own size (AshSky.umbrellaDistance
// is the same on the server, which lays its ash under this outline). With lobes it also bulges and bays round its rim,
// three, five and eight to the round, by the scene's seed: the server knows nothing of those.
float umbrellaRho(vec2 m, float lobed) {
    float dl = length(Drift);
    float rho = length(m);
    vec2 q = m;
    if (dl > 1.0e-4 && Shape.w > 0.0) {
        float wind = min(1.0, dl / (0.35 * Shape.w));
        vec2 w = Drift / dl;
        float s = dot(m, w), t = dot(m, vec2(-w.y, w.x));
        float downwind = s >= 0.0 ? 1.0 + 0.8 * wind : 1.0 - 0.3 * wind;
        q = vec2(s / downwind, t / (1.0 - 0.1 * wind));
        rho = length(q);
    }
    if (lobed <= 0.0 || rho < 1.0e-4) return rho;
    float a = atan(q.y, q.x);
    float lobes = 0.085 * sin(3.0 * a + Seed * 6.1) + 0.06 * sin(5.0 * a - Seed * 9.7 + 1.3)
            + 0.035 * sin(8.0 * a + Seed * 3.3 + 0.5);
    // Three smooth waves round the rim alone made an outline as regular as a cog's, and from under the umbrella its
    // long straight-looking stretches read as the sides of a square. Bays and bulges a few kilometres across break it:
    // one read of the cube's smooth swirl at a coarse level (a small cube, cheap to read), seven hundredths of the rho
    // at most either way, fixed in the umbrella's own frame so they spread out with it. Client only, like the waves.
    float bays = textureLod(Noise, vec3(q * 0.09, Seed * 1.3 + 0.61), 2.0).a;
    lobes += 0.07 * clamp(2.4 * (bays - SWIRL_MEAN), -1.0, 1.0);
    // None on a cloud just born, and none at its middle, where the bearing means nothing.
    return rho / (1.0 + lobed * lobes * smoothstep(0.15, 0.8, Shape.w) * smoothstep(0.0, 0.3 * Shape.w, rho));
}

// How deep the rim's lobes go on an umbrella of radius u, units: a few hundred blocks on a grown one, and never
// more than half the umbrella's own radius, so a young small umbrella's rim does not billow out several times as far
// as the umbrella reaches. The box's reach (main) is worked out from the same.
float rimLobe(float u) {
    return min(0.45 + 0.03 * u, 0.5 * u);
}

float umbrellaShape(vec3 p, out float size) {
    size = 0.3;
    umbrellaUnder = 0.0;
    umbrellaEdge = 10.0;
    float u = Shape.w;
    if (u <= 0.02) return -10.0;
    vec2 middle = p.xz - Drift * 0.55;
    float rho = umbrellaRho(middle, 1.0);
    float e = rho / u;
    umbrellaEdge = e;
    float th = 0.16 + 0.30 * sqrt(max(0.0, 1.0 - e * e)) * min(1.0, u * 1.5);
    // The rim's ash curls up a little as it runs out against the air over it, a few tens of blocks.
    float mid = NEUTRAL + 0.15 * (1.0 - min(e, 1.0)) + 0.06 * smoothstep(0.8, 1.0, e);
    // How deep the lobes go. Tied to the slab's thickness alone, they were shallowest at the rim, where the slab is
    // thinnest, and the rim stood out from under the umbrella as a thin flat plate with a smooth edge, the outline's
    // long stretches as straight as a square's sides. Out at the rim the lobes go as deep as the umbrella is big (a
    // few hundred blocks): the rim billows out and in, its foot hanging lower here and higher there. Eased in over a
    // tenth of the radius, so no seam shows where the deeper lobes begin.
    size = mix(th * 1.4, max(th * 1.4, rimLobe(u)), smoothstep(0.7, 0.8, e));
    // The lower half of the umbrella away from its rim: the rim stands up as a wall and is lit as one.
    umbrellaUnder = sat((mid - p.y) / th) * (1.0 - smoothstep(0.7, 0.95, e));
    // No pouches (mammatus) hang from the underside: tried as one more read of the noise in the layer under the
    // umbrella, they cost a fifth of the frame looking up from under it and could hardly be told from the lobes.
    // The slab's top and foot meet the rim's wall in a rounded crease (a smooth minimum, some eighty blocks round), not
    // the sharp corner of a plate's edge.
    return smoothMin(th - abs(p.y - mid), (u - rho) * 0.7, 0.08);
}

float surgeShape(vec3 p, float ground, out float e, out float size) {
    e = 10.0;
    size = 0.2;
    if (Shape.y <= 0.02 || Linger.y <= 0.02) return -10.0;
    // In the caldera's own frame: its long way along the caldera's, as the server's sweep reads it.
    vec2 q = vec2(p.x * CurrentTurn.x - p.z * CurrentTurn.y, p.x * CurrentTurn.y + p.z * CurrentTurn.x);
    e = length(q / Shape.yz);
    float h = p.y - ground;
    // Clouds lofting off the hot current behind its front: a round hump over each cell of cellular noise, so each
    // rises as a separate rounded thermal. (Read as plateaus of the billow noise they stood up as tall smooth-sided
    // tents near the eye.) The same read gives the front its own heads, taller and lower along it: a front of one
    // height all round stood up near the eye as one smooth wall.
    vec4 n = smoothNoise(vec3(p.x * 0.45, Seed + 0.5, p.z * 0.45), Quality.w);
    float loft = dome(n.b, 0.75);
    float wall = 0.06 + 0.20 * smoothstep(0.55, 0.97, e) * (0.45 + 0.9 * smoothstep(0.2, 0.7, n.g))
            + 0.08 * sat(Shape.y / 2.0);
    float lofting = 0.55 * loft * smoothstep(0.25, 0.7, e) * (1.0 - smoothstep(0.8, 0.97, e)) * sat(Shape.y / 1.5);
    // Sloping down to nothing at the rim, not a cliff; ended, lobes and all, where the server's current ends
    // (CalderaFallout.inCurrent, BURN 1): drawn past it, a village it never reached stood under its rim's sheet.
    float rim = smoothstep(1.0, 0.78, e);
    wall *= Linger.y * rim;
    lofting *= Linger.y;
    size = wall + lofting * 0.5;
    return min(wall + lofting - h, (1.0 - e) * min(Shape.y, Shape.z));
}

float dust;     // kept for the albedo below; the wave raises no dust in the volume

// Where this pixel's ray meets the terrain, when its depth is known (the game's own, or Distant Horizons'), units from
// the vent: a smaller eruption's current (a summit's) lies on that surface round it, whatever the coarse ground says,
// so the flanks it runs down are not left clear where the coarse ground lies under them.
bool hitKnown = false;
vec3 hitAt = vec3(0.0);
// Whether this pixel is known to be sky all the way out: the game's depth and the far terrain's both say so.
bool skyKnown = false;

// All shapes together; lowWeight is how much of it is the current on the ground rather than a column.
float shapeAt(vec3 p, out float e, out float lowWeight, out float ground, out float size) {
    ground = p.y < 800.0 / UnitBlocks ? groundAt(p.xz) : 0.0;
    if (hitKnown && p.y < 800.0 / UnitBlocks) {
        float across = length(p.xz - hitAt.xz) * UnitBlocks;
        ground = mix(ground, max(ground, hitAt.y), 1.0 - smoothstep(40.0, 120.0, across));
    }
    float s1, s2;
    float column = columnShape(p, s1);
    float u = umbrellaShape(p, s2);
    float high = column;
    size = s1;
    if (u > high) { high = u; size = s2; }
    float vents = -10.0;
    for (int i = 0; i < VENTS; i++) {
        float v = ventShape(p, i, s2);
        vents = max(vents, v);
        if (v > high) { high = v; size = s2; }
    }
    float low = surgeShape(p, ground, e, s2);
    lowWeight = smoothstep(-0.05, 0.05, low - high);
    if (low > high) size = s2;
    shapeUmbrella = smoothstep(-0.05, 0.05, u - max(column, vents));
    shapeVent = smoothstep(-0.05, 0.05, vents - max(column, u));
    dust = 0.0;
    return max(high, low);
}

// The way the ash moves at p, units a second, from what p is a part of (the shares the last shapeAt left): up the
// columns and a little out from the main one's axis, so its lobes climb and roll outward; out from the umbrella's middle,
// fastest near the column and slower as it spreads, a sheet thinning as it widens; out from the vent along the ground in
// the current, lifting a little. Slower before the main blast, while only the ring's vents and the opening column run.
vec3 flowAt(vec3 p, float lowWeight) {
    float pace = 0.4 + 0.6 * smoothstep(-2.0, 6.0, Clock.y);
    float k = clamp(p.y, 0.0, max(Shape.x, 0.0)) / 4.0;
    vec2 off = p.xz - Drift * k * k * 0.5;
    float r = length(off);
    vec2 out1 = off / max(r, 0.03);
    // Out from the main column's axis only, not from the ring's vents: their own columns just climb.
    float outward = 0.010 * smoothstep(0.05, 0.3, r) * (1.0 - shapeVent);
    vec3 column = vec3(out1.x * outward, 0.030, out1.y * outward);
    vec2 um = p.xz - Drift * 0.55;
    float ru = length(um);
    vec2 out2 = um / max(ru, 0.03);
    float spread = 0.028 * sqrt(0.8 / max(ru, 0.8)) * smoothstep(0.1, 0.5, ru);
    vec3 umbrella = vec3(out2.x * spread, 0.004, out2.y * spread);
    vec2 out3 = p.xz / max(length(p.xz), 0.05);
    vec3 current = vec3(out3.x * 0.016, 0.003, out3.y * 0.016);
    return mix(mix(column, umbrella, shapeUmbrella), current, lowWeight) * pace;
}

// How far out the lobes can push a surface of this size.
float lobeReach(float size) {
    return 0.55 * min(0.6 / LobeScale, size * 0.8) + 0.65 * min(0.25 / LobeScale, size * 0.8) + 0.06 / LobeScale;
}

// The ash's density at p: the shape's surface pushed out into rounded lobes on lobes (cellular noise at three
// sizes, each as deep as the shape is big there), a crisp edge. Quality -1: the shape and its big lobes only (for the
// light's long last step, where the middle lobes are lost in the bulk); 0: and the middle lobes (for the light's
// short steps); 1: and the fire; 2: and the smallest lobes, near the eye.
float density(vec3 p, float sd, float size, float e, float lowWeight, float ground, int quality, out float fire,
              out float shell) {
    fire = 0.0;
    lobeOpen = 1.0;
    shell = sd + lobeReach(size);
    if (sd < -lobeReach(size)) return 0.0;
    // The lobes ride the flow; each layer at its own pace, the small faster than the big, so the small lobes roll up
    // over the big ones as in a churning column instead of the whole sliding as one.
    vec3 flow = flowNow;
    // The ground current is a few hundred blocks thick, not kilometres: its lobes come
    // smaller (more to a kilometre), or its front stood up near the eye as one smooth dome the height of a
    // hill.
    float fine = 1.0 + 0.8 * lowWeight;
    float level = lobeLevel(quality);
    // A smaller eruption's billows finer in the unit (LobeScale), as near as they are seen.
    float lobe = fine * LobeScale;
    vec3 pw = p + warpNow;
    float big = flowLobes(0, pw * (0.42 * lobe) + vec3(Seed, 0.0, Seed * 0.7), flow * (0.8 * 0.42 * lobe), level);
    float mid = quality < 0 ? LOBE_MEAN
            : flowLobes(1, TURN * (pw * lobe) + vec3(0.37, Seed, 0.11), TURN * (flow * (1.35 * lobe)), level);
    // The middle lobes swell and sink back, at a phase that runs out from each big lobe's middle: the surface
    // boils, new lobes pushing up where the last ones sank. No extra read of the noise.
    float swell = 1.0 + 0.18 * sin(Clock.x * 0.21 + big * 8.0 + Seed * 6.283);
    float ramp = 0.05 + 0.05 * size;
    // A current thinning as the eruption wanes (Linger.y) is no thicker than the ramp in from its surface: it never
    // came to its full density and went thin and grey all over long before it went. While it thins, its ramp is no
    // more than half its thickness, so what is left of it stays solid ash. A full current is as before.
    ramp = mix(ramp, min(ramp, max(0.5 * size, 0.012)), lowWeight * (1.0 - smoothstep(0.5, 1.0, Linger.y)));
    // The current's skirt: its lowest forty blocks, inside the shape, where the lobes are kept from cutting in. The
    // creases between the lobes ran down to the ground there, and from afar the current's foot stood on the land as a
    // row of separate heaps with the land showing between them, easy to lose against the far terrain. In the skirt a
    // lobe may push the surface out but not in, and the ash starts already inside the ramp, so the foot is a solid
    // sheet on the ground. Faded out at the rim's last few hundredths, where the current slopes down to nothing, and
    // near the eye, where its lobes are seen as they are.
    float skirt = 0.0;
    if (lowWeight > 0.0) {
        skirt = lowWeight * (1.0 - smoothstep(0.0, 40.0 / UnitBlocks, p.y - ground)) * (1.0 - smoothstep(0.94, 1.0, e))
                * smoothstep(0.0, 15.0 / UnitBlocks, sd) * smoothstep(0.5, 2.0, length(p - Eye));
    }
    float lobeBig = min(0.6 / LobeScale, size * 0.8) * (1.0 - 0.4 * lowWeight) * (big - 0.4);
    float lobeMid = min(0.25 / LobeScale, size * 0.8) * (mid - 0.4) * swell;
    float s = sd + mix(lobeBig, max(lobeBig, 0.0), skirt) + mix(lobeMid, max(lobeMid, 0.0), skirt) + skirt * ramp;
    // In the crease where lobes meet the sky is half shut out; on a crown it is all there.
    lobeOpen = (0.5 + 0.5 * mid) * (0.72 + 0.28 * big);
    if (quality >= 2) {
        // Only near the surface: deeper in, or further out, than the small lobes and billows can reach, they change
        // nothing that is seen, and are not read.
        float smallDepth = 0.9 * min(0.1 / LobeScale, size * 0.8);
        float leastDepth = 0.8 * min(0.035 / LobeScale, size * 0.5);
        float edge = 0.5 * smallDepth + 0.55 * leastDepth;
        if (s > -edge && s < ramp + edge) {
            float small = flowChannel(2, p * (1.25 * LobeScale) + vec3(0.71, 0.23, Seed), flow * (1.7 * 1.25 * LobeScale),
                    max(levelFor(1.25 * LobeScale, CUBE), level), 1, PUFF_MEAN);
            float smallPush = smallDepth * (small - 0.5);
            s += mix(smallPush, max(smallPush, 0.0), skirt);
            // Close by, the finest billows too, from their own small cube: they round the lobes' edges into heads.
            float leastEdge = 0.55 * leastDepth;
            if (s > -leastEdge && s < ramp + leastEdge) {
                float least = flowDetail(3, p * (7.2 * LobeScale) + vec3(0.29, Seed, 0.83), flow * (2.2 * 7.2 * LobeScale),
                        levelFor(7.2 * LobeScale, float(textureSize(DetailNoise, 0).x)));
                s += leastDepth * (least - 0.5);
            }
            lobeOpen *= 0.86 + 0.28 * small;
        }
    }
    lobeOpen = min(lobeOpen, 1.0);
    shell = s;
    float d = smoothstep(0.0, ramp, s);
    // The umbrella's outermost rim, past nine tenths of the way out by its outline, thins to a third: the last of the
    // ash spreading into the clear air, so its edge against the sky is soft and not a hard opaque line.
    d *= mix(1.0, mix(0.35, 1.0, 1.0 - smoothstep(0.92, 1.08, umbrellaEdge)), shapeUmbrella);
    // And the umbrella fades out over the last two hundred blocks inside the box's side faces: where the box cuts
    // into a far lobe the cut is soft, never a straight line drawn on the sky. (A fifth of a unit: two hundred blocks
    // at the caldera's.) Not the current on the ground: the box reaches a tenth of a unit past its own end, and the
    // fade, laid over all, thinned its tip, the far front grey and see-through where it runs out longest.
    d *= mix(1.0, smoothstep(0.0, 0.2, boxReach - max(abs(p.x), abs(p.z))), shapeUmbrella * (1.0 - lowWeight));
    if (quality <= 0 || d <= 0.0) return d;

    // Where the fire shows through: only low down, where there is fire to show.
    float pocket = 0.0;
    if (p.y < 1.1) {
        float swirl = flowChannel(1, p * 0.8 + vec3(0.5, Seed, 0.2), flow * 0.8, level, 3, SWIRL_MEAN);
        pocket = smoothstep(0.5, 0.8, swirl);
    }
    float h = max(p.y - ground, 0.0);
    float foot = exp(-max(p.y + VentDrop, 0.0) / 0.15) * (1.0 - lowWeight);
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
        fire += (0.9 * throat + 1.6 * burst * ball) * smoothstep(0.0, 2.0, vage) * (0.4 + 0.6 * pocket)
                * (0.55 + 0.45 * nightness);
    }
    return d;
}

// How near xz is to a vent that has opened, 1 on one: the main vent at the middle, the ring's vents smaller.
float ventNear(vec2 xz) {
    float near = exp(-length(xz) / 0.45);
    for (int i = 0; i < VENTS; i++) {
        if (ventAge(i) > 0.0) near = max(near, exp(-length(xz - ventAt(i)) / 0.25));
    }
    return near;
}

// The ash's own colour. A Plinian column is dark brown-grey low down, where the ash is coarse and thick and the vents
// throw out rock; the fine ash that spreads in the umbrella is a paler grey, its underside darker; the current on the
// ground is brown, the clouds lofting off it greyer as they rise.
vec3 ashColour(vec3 p, float lowWeight, float vent, float umbrella, float under, float ground) {
    vec3 column = mix(vec3(0.42, 0.36, 0.31), vec3(0.55, 0.52, 0.49), smoothstep(0.1, 2.6, p.y));
    column *= 1.0 - 0.12 * vent;
    vec3 spread = mix(vec3(0.58, 0.56, 0.53), vec3(0.52, 0.49, 0.46), under);
    vec3 high = mix(column, spread, umbrella);
    vec3 current = mix(vec3(0.45, 0.38, 0.31), vec3(0.53, 0.48, 0.43), smoothstep(0.05, 0.4, p.y - ground));
    return mix(high, current, lowWeight);
}

// How much the umbrella overhead keeps off p: of the sun's light along the sun's way, and of the sky's from above.
vec2 underUmbrella(vec3 p) {
    if (Shape.w <= 0.05) return vec2(0.0);
    float base = NEUTRAL - 0.12;
    if (p.y >= base) return vec2(0.0);
    vec2 middle = Drift * 0.55;
    float overhead = 1.0 - smoothstep(Shape.w * 0.8, Shape.w, umbrellaRho(p.xz - middle, 1.0));
    float sun = 0.0;
    if (sunDir.y > 0.02) {
        vec2 q = p.xz + sunDir.xz * ((base - p.y) / sunDir.y);
        sun = 1.0 - smoothstep(Shape.w * 0.8, Shape.w, umbrellaRho(q - middle, 1.0));
    }
    float grown = smoothstep(0.0, 0.8, Shape.w);
    return vec2(0.85 * sun, 0.55 * overhead) * grown;
}

// How much ash lies between p and the sun: steps short to long (one long one where little of it will show). With
// three steps the first two are short, inside a lobe's own size, so a lobe that stands between p and the sun shades it:
// the crease on a lobe's far side goes dark, its crown stays lit.
// The short steps count only ash lying deeper in the lobes than p itself (own: p's own surface value): the sample the
// eye sees sits a little under the surface, and counting the thin layer over it shaded every face, the sunlit ones
// too, by a third or more. The long step counts all the ash, for the bulk of the column.
float sunDepth(vec3 p, int steps, float own) {
    float depth = 0.0;
    float along = 0.0;
    float s = steps >= 4 ? 0.03 : steps == 3 ? 0.035 : steps == 2 ? 0.06 : 0.2;
    float grow = steps >= 4 ? 2.8 : steps == 3 ? 3.4 : 7.0;
    for (int k = 0; k < steps; k++) {
        vec3 at = p + sunDir * (along + s * 0.5);
        along += s;
        float e, low, ground, size, fire, shell;
        float sd = shapeAt(at, e, low, ground, size);
        density(at, sd, size, e, low, ground, k == steps - 1 ? -1 : 0, fire, shell);
        float over = k == steps - 1 ? shell : shell - max(own, 0.0);
        depth += smoothstep(0.0, 0.08, over) * s;
        s *= grow;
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
    float rw = WaveFront;
    // No pressure wave at all (a small volcano's own eruption).
    if (rw < 0.0) return;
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
    // Boosted, a ring rather than a filled disc: less of the wake behind its front.
    float tail = k == 3 ? 0.35 : mix(0.35, 0.15, WaveBoost), tailW = k == 3 ? 3.0 : mix(3.0, 2.0, WaveBoost);
    for (int j = 0; j < 10; j++) {
        vec3 x = Eye + ray * mix(ta, tb, (float(j) + 0.5) / 10.0);
        float behind = rw - length(x.xz);
        float trail = behind > 0.0 ? tail * exp(-behind / (tailW * w)) : 0.0;
        float band = exp(-behind * behind / (w * w)) + trail;
        float across = k == 3 ? 1.0 - sat(x.y / th) : 1.0 - pow(sat(abs(x.y - level) / th), 2.0);
        float patches = smoothstep(0.25, 0.75, textureLod(Noise, vec3(x.xz * 1.1, 0.2 * float(k) + Seed), 0.0).r);
        depth += band * across * mix(0.2, 1.0, patches);
    }
    // Boosted, no thicker as it spreads (the band's width grows with it), and fading by how far it has run: strong
    // round the vent, half gone by a kilometre, gone by some two and a half.
    float boost = k == 3 ? 10.0 : 16.0 * mix(1.0, 0.15 / w, WaveBoost);
    depth *= (tb - ta) / 10.0 * boost;
    float spread = 1.0 - smoothstep(0.25, 3.0, rw);
    spread *= spread;
    float rise = k == 3 ? smoothstep(0.2, 2.5, age)
            : mix(smoothstep(0.2, 2.5, age), smoothstep(0.2, 1.0, age) * spread, WaveBoost);
    float fade = rise * (1.0 - smoothstep(life * 0.45, life, age));
    float most = k == 3 ? 0.7 : mix(0.5, 0.85, WaveBoost);
    waveA[k] = (1.0 - exp(-depth)) * fade * most;
    waveT[k] = (ta + tb) * 0.5;
    // Grey, lit like a thin cloud; never pure white.
    waveC[k] = k == 3 ? vec3(0.62, 0.53, 0.42) * lit
            : mix(vec3(0.60, 0.62, 0.65), vec3(0.90, 0.91, 0.93), WaveBoost) * min(lit, vec3(mix(1.1, 1.2, WaveBoost)));
}

vec3 pointAtDepth(float depth) {
    vec4 view = InverseProjection * vec4(screenUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return (ViewToWorld * vec4(view.xyz / view.w, 0.0)).xyz / UnitBlocks;
}

// The distance straight ahead of the eye at one of Distant Horizons' depths, worked back through its own projection
// (DhDepthRow: what its third and fourth rows hold for the depth and the one). Whatever its planes are and whichever
// way its depth runs: read off the near and far planes it reports, by the usual formula, every far mountain came out
// some four hundred blocks off, and the ash that lay on it was looked for there and not found.
float dhAhead(float depth) {
    float ndc = depth * 2.0 - 1.0;
    float under = ndc * DhDepthRow.z - DhDepthRow.x;
    if (abs(under) < 1.0e-7) return 1.0e7;
    return max(-(DhDepthRow.y - ndc * DhDepthRow.w) / under, 0.0);
}

// The same for Distant Horizons' depth, drawn with its own projection: the distance straight ahead from its depth
// (dhAhead), then along this pixel's way.
vec3 pointAtDhDepth(float depth) {
    float ahead = dhAhead(depth);
    vec4 view = InverseProjection * vec4(screenUV * 2.0 - 1.0, 1.0, 1.0);
    vec3 way = view.xyz / view.w;
    return (ViewToWorld * vec4(way * (ahead / max(-way.z, 1e-4)), 0.0)).xyz / UnitBlocks;
}

// The ground's top in one texel of the mask, blocks over the world floor; 0 where nothing is known.
float maskTop(ivec2 c) {
    vec4 t = texelFetch(SurfaceMask, c, 0);
    return floor(t.r * 255.0 + 0.5) + 256.0 * floor(t.g * 255.0 + 0.5);
}

// How open to the sky a surface is: lit at the ground's top, dark well under it (caves, rooms under a roof). The tops
// are blended between the four texels round the point, so the answer runs smoothly over the ground: the earlier
// lowest-of-nine read stepped from texel to texel on every slope, which drew the stripes. The ramp is narrow, so a
// floor a storey under its roof or a shallow cave's floor is already dark; a cliff's face under an overhang darkens a
// little with it.
float skyOpen(vec3 at) {
    vec3 blocks = at * UnitBlocks;
    // A texel holds the block at its north-west corner; that block's middle is half a block in.
    vec2 cell = (blocks.xz - MaskCorner.xz - 0.5) / MaskCell;
    ivec2 size = textureSize(SurfaceMask, 0);
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= float(size.x - 1) || cell.y >= float(size.y - 1)) return 1.0;
    ivec2 c = ivec2(floor(cell));
    vec2 f = cell - floor(cell);
    float t00 = maskTop(c), t10 = maskTop(c + ivec2(1, 0)), t01 = maskTop(c + ivec2(0, 1)), t11 = maskTop(c + ivec2(1, 1));
    if (min(min(t00, t10), min(t01, t11)) < 1.0) return 1.0;
    float top = mix(mix(t00, t10, f.x), mix(t01, t11, f.x), f.y);
    return smoothstep(-3.5, -1.5, blocks.y + MaskCorner.y - top);
}

// The same for the march: the ground under any canopy of leaves (the mask's blue), so the current runs under the
// crowns, not only over them; the light on the terrain keeps the crowns' top (skyOpen).
float skyOpenUnderLeaves(vec3 at) {
    vec3 blocks = at * UnitBlocks;
    vec2 cell = (blocks.xz - MaskCorner.xz - 0.5) / MaskCell;
    ivec2 size = textureSize(SurfaceMask, 0);
    if (cell.x < 0.0 || cell.y < 0.0 || cell.x >= float(size.x - 1) || cell.y >= float(size.y - 1)) return 1.0;
    ivec2 c = ivec2(floor(cell));
    vec2 f = cell - floor(cell);
    float t00 = maskTop(c), t10 = maskTop(c + ivec2(1, 0)), t01 = maskTop(c + ivec2(0, 1)), t11 = maskTop(c + ivec2(1, 1));
    if (min(min(t00, t10), min(t01, t11)) < 1.0) return 1.0;
    t00 -= floor(texelFetch(SurfaceMask, c, 0).b * 255.0 + 0.5);
    t10 -= floor(texelFetch(SurfaceMask, c + ivec2(1, 0), 0).b * 255.0 + 0.5);
    t01 -= floor(texelFetch(SurfaceMask, c + ivec2(0, 1), 0).b * 255.0 + 0.5);
    t11 -= floor(texelFetch(SurfaceMask, c + ivec2(1, 1), 0).b * 255.0 + 0.5);
    float top = mix(mix(t00, t10, f.x), mix(t01, t11, f.x), f.y);
    return smoothstep(-3.5, -1.5, blocks.y + MaskCorner.y - top);
}

// Lightning in the column: a stroke now and then, somewhere up it. Its place by the scene's clock and seed, how bright
// the stroke itself is now (over in a twentieth of a second) and, returned, how bright the light it throws is: the ash
// round it and the land under it hold that a little longer than the stroke lasts. The stroke lit only its own channel,
// a line drawn on a dark cloud; a real one lights the whole of the cloud's side and the ground for kilometres.
// Which stroke, where and how strong is chosen outside (CalderaLightning), so that the game can flash its sky with
// the strong ones: here only how the light of it goes.
float lightning(out vec3 strikeAt, out float bolt, out float burst) {
    burst = Bolt.x;
    float struck = Strike.w;
    float f = Bolt.y;
    bolt = min(1.0, struck) * exp(-f * 30.0);
    strikeAt = Strike.xyz;
    // Two flickers and an afterglow, as a stroke and its return strokes go.
    return struck * (exp(-f * 11.0) + 0.5 * exp(-abs(f - 0.11) * 40.0));
}

// What the eruption does to the terrain seen at offset from the eye: the flash and, after dark, the fire light it, and
// a stroke of lightning in the column for the moment it lasts; by day the umbrella's shadow darkens it. Returned as a colour and the share of it laid over the terrain.
// Every term is a function of the terrain's place in the world alone (its distance from the vent, the sun's way through
// the umbrella, whether the sky reaches it), read at the screen's own size from the depth: so it holds still as the
// eye turns. Faint on purpose, and faded out before the edge of the game's own terrain, where the far terrain drawn
// by others (Distant Horizons) gets none and no edge should show.
vec4 groundLight(vec3 offset) {
    float fade = 1.0 - smoothstep(0.65 * Reach, Reach, length(offset.xz));
    if (fade <= 0.0) return vec4(0.0);
    vec3 at = Eye + offset;
    vec3 toward = vec3(0.0, 0.28, 0.0) - at;
    float distanceSquared = dot(toward, toward);
    float flash = Clock.z * 0.35 / (1.0 + distanceSquared * 0.05);
    float glow = TerrainGlow * nightness * 0.20 / (1.0 + distanceSquared * 0.35);
    float lit = min(0.5, flash + glow) * fade;
    // Under a shader pack (Pass 4) the lightning's light alone: the pack lights and shades its own terrain, but it
    // knows nothing of a stroke in the column, and the land stayed dark under a cloud lit blue-white.
    if (Pass == 4) lit = 0.0;
    vec3 colour = mix(vec3(1.0, 0.46, 0.17), vec3(1.0, 0.83, 0.55), flash / max(0.001, flash + glow));
    // The lightning's own: blue-white, from where the stroke stands, on the land that faces it; most after dark.
    vec3 strikeAt;
    float boltNow, burstNow;
    float sheet = lightning(strikeAt, boltNow, burstNow);
    if (sheet > 0.02) {
        vec3 away = at - strikeAt;
        float struck = sheet * (0.28 + 0.62 * nightness) / (1.0 + dot(away, away) * 0.45) * fade;
        colour = (colour * lit + vec3(0.72, 0.8, 1.0) * struck) / max(0.001, lit + struck);
        lit = min(0.8, lit + struck);
    }
    float shade = 0.0;
    if (Pass != 4 && Shape.w > 0.05 && sunDir.y > 0.05) {
        vec2 under = at.xz + sunDir.xz * ((NEUTRAL - at.y) / sunDir.y) - Drift * 0.55;
        shade = 0.3 * (1.0 - smoothstep(Shape.w * 0.8, Shape.w, umbrellaRho(under, 1.0))) * smoothstep(0.0, 0.6, Shape.w)
                * (1.0 - nightness) * fade;
        // The light map darkens the same ground under the ash already: only the shadow's outline is laid on it then.
        shade *= 1.0 - 0.65 * clamp(AshDark, 0.0, 1.0);
    }
    // Neither the light nor the shadow reaches under a roof: a torch-lit room stays as it was.
    if (lit > 0.002 || shade > 0.002) {
        float open = skyOpen(at);
        lit *= open;
        shade *= open;
    }
    float alpha = 1.0 - (1.0 - shade) * (1.0 - lit);
    return vec4(alpha > 0.0 ? colour * lit / alpha : vec3(0.0), alpha);
}

// The share of the game's own fog over a sample at this many units from the eye. The game's ordinary fog ends at its
// render distance, short of the cloud kilometres off, which stands up out of it as the sky does: there it is left to
// the haze. Only a fog closing in well short of the render distance (under water, blindness, a thick-fog biome or a
// mod's fog) lies over the cloud too, as it lies over the terrain.
float gameFog(float at) {
    if (CloudFogEnd <= 0.0) return 0.0;
    // Only a fog well inside the render distance counts (a mist, water, blindness): the ash's own haze over the
    // terrain, a quarter or so short of it, must not wash the cloud out to one flat colour. Never the whole of it.
    float thick = 1.0 - smoothstep(0.2, 0.35, CloudFogEnd / max(Reach * UnitBlocks, 1.0));
    return 0.85 * thick * smoothstep(CloudFogStart, max(CloudFogEnd, CloudFogStart + 1.0), at * UnitBlocks);
}

void main() {
    sunDir = normalize(SunDir);
    nightness = 1.0 - sat(dot(SunColor, vec3(0.33)) * 1.6);
    flowNow = vec3(0.0);
    warpNow = vec3(0.0);
    footprint = 0.0;
    vec3 ray = normalize(worldRay);
    float far = 60.0;
    if (Pass == 3 || Pass == 4) {
        // At the screen's own size, apart from the half-size ash: in that its derivatives and edges came out in rows.
        // Each pixel reads its own depth texel, no filtering, no derivatives.
        float depth = texelFetch(SceneDepth, ivec2(screenUV * vec2(textureSize(SceneDepth, 0))), 0).r;
        if (depth >= 0.999999) discard;
        vec4 light = groundLight(pointAtDepth(depth));
        if (light.a < 0.002) discard;
        fragColor = vec4(light.rgb * light.a, light.a) * Opacity;
        return;
    }
    if (Pass != 0) {
        // The depth texel under this pixel's middle, found the same way the blit finds it for this texel, so the blit
        // can tell which of the ash's texels saw the same surface as the screen's pixel.
        vec2 ratio = vec2(textureSize(SceneDepth, 0)) / max(HalfSize, vec2(1.0));
        float depth = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy * ratio), 0).r;
        if (depth < 0.999999) {
            far = length(pointAtDepth(depth));
        } else if (Pass == 1) {
            // Sky to the game, but Distant Horizons may have drawn its far terrain there, over the sky pass's ash: the ash
            // in front of that terrain is laid again here, out to it.
            float dh = DhDepthParams.x > 0.5 ? texelFetch(DhDepth, ivec2(screenUV * vec2(textureSize(DhDepth, 0))), 0).r
                    : 1.0 - DhDepthParams.w;
            // Its far end (1, or 0 reversed): sky, which the sky pass drew.
            if (DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999) discard;
            far = length(pointAtDhDepth(dh));
        } else if (DhDepthParams.x > 0.5) {
            // Under a shader pack (pass 2, the whole cloud in one): the far terrain's depth as the pack's pipeline
            // keeps it. Where it shows terrain the ray ends there; where it shows none either, the ray is known to
            // clear the land, and the coarse ground has no say in where the ash stops.
            float dh = texelFetch(DhDepth, ivec2(screenUV * vec2(textureSize(DhDepth, 0))), 0).r;
            if (DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999) skyKnown = true;
            else far = length(pointAtDhDepth(dh));
        }
        // A summit's current on the surface this ray meets (a smaller unit than the caldera's). The caldera's too,
        // past the game's own terrain: there the coarse ground is all it knew, forty-eight blocks a texel and nothing
        // past six kilometres, and the far current lay under the hills Distant Horizons drew or floated over its
        // valleys, cut off along their skylines. Nearer, the game's own chunks are in the mask and it lies right.
        if (far < 59.0 && (UnitBlocks < 999.0 || far > Reach * 0.9)) {
            hitKnown = true;
            hitAt = Eye + ray * far;
        }
    }

    vec3 lit = vec3(dot(SkyColor, vec3(0.3333))) * 0.75 + SunColor * 0.4;
    for (int k = 0; k < 3; k++) waveLayer(k, ray, far, lit);
    waveA[3] = 0.0;
    waveT[3] = 1.0e9;

    // The box everything stands in.
    float drift = length(Drift);
    float top = max(max(Shape.x, Shape.w > 0.02 ? NEUTRAL + 0.6 : 0.0), 2.3) + 0.7;
    // The umbrella's own reach: drawn out downwind by the wind's share and lobed (umbrellaRho).
    float windShare = drift > 1.0e-4 && Shape.w > 0.0 ? min(1.0, drift / (0.35 * Shape.w)) : 0.0;
    // Its waves and bays push the rim out by a quarter at most (1.26), and the rim's deep lobes push it out further
    // still, by as far as lobes of the rim's size can reach (umbrellaShape, lobeReach) over the outline's own slope
    // (0.7): left out, the box cut the outermost lobes off along a straight line.
    float rimPush = Shape.w > 0.02 ? lobeReach(rimLobe(Shape.w)) / 0.7 : 0.0;
    float reach = max(max((Shape.w + rimPush) * (1.0 + 0.8 * windShare) * 1.26 + drift * 0.55, max(Shape.y, Shape.z)),
            RING * 1.15 + 0.5);
    reach = max(reach, (ColumnBase + 0.15 * Shape.x) * 1.5 + drift * 0.5) + 0.1;
    boxReach = reach;
    // Under the vent: the caldera's own allowance; a summit's (a smaller unit) down to the lowest ground groundAt allows.
    // The caldera's, where this ray's depth is known, down to the lowest ground too: its current runs out over land
    // lower than the vent, and a floor forty blocks under the vent cut it off in the far valleys. A ray that knows no
    // depth (the sky pass) keeps the shallow floor, or the current would be drawn under the hills it runs behind.
    float shallow = far < 59.0 ? GroundLow - 0.03 : -0.04;
    float floorY = UnitBlocks > 999.0 ? shallow : GroundLow - 30.0 / UnitBlocks;
    vec3 low = vec3(-reach, min(-0.3, floorY - 0.05), -reach), high = vec3(reach, top, reach);
    vec3 inverse = 1.0 / mix(vec3(0.00001), ray, greaterThan(abs(ray), vec3(0.00001)));
    vec3 a = (low - Eye) * inverse, b = (high - Eye) * inverse;
    vec3 nearSide = min(a, b), farSide = max(a, b);
    float enter = max(0.0, max(nearSide.x, max(nearSide.y, nearSide.z)));
    float leave = min(far, min(farSide.x, min(farSide.y, farSide.z)));
    // Under the ground there is nothing to see, and the sky pass has no terrain depth to stop it: stop at a level a
    // little under the vent's.
    if (ray.y < -0.0005) leave = min(leave, (floorY - Eye.y) / ray.y);

    float cosine = dot(ray, sunDir);
    // Ash absorbs much of what it scatters: a softer forward peak than water cloud, so a lobe against the sun gets a
    // bright rim and not a blown white one.
    float phase = 0.5 * henyey(cosine, 0.4) + 0.5 * henyey(cosine, -0.15);
    // A fixed subpixel phase breaks up slice contours without frame-to-frame noise.
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    // Lightning in the column: a bolt now and then, somewhere up it, and the light it throws on the ash round it.
    vec3 strikeAt;
    float bolt, strikeBurst;
    float sheet = lightning(strikeAt, bolt, strikeBurst);
    vec2 strike = strikeAt.xz;
    float strikeY = strikeAt.y;

    vec3 haze = CloudFogEnd > 0.0 ? CloudFogColor : SkyColor * 1.05 + 0.03;
    // The weather's air round this pixel, read once for the whole march: a sixty-fourth of the screen across (the
    // copy's fourth smaller level), so a sunlit field or a dark ridge just behind a thin edge is averaged away. This
    // picture is the ash's own size, the copy the screen's quarter: the same share of each.
    // Under a shader pack (AirFit.x 2) the haze colour instead: the pack lays its own grading on it. Either a little
    // darker (AirTone.x); the haze colour with most of its hue taken out (AirTone.z).
    vec3 seen = textureLod(SceneKey, gl_FragCoord.xy / max(HalfSize, vec2(1.0)), 4.0).rgb;
    float airPack = step(1.5, AirFit.x);
    vec3 hazeAsh = mix(haze, vec3(dot(haze, vec3(0.2126, 0.7152, 0.0722))), AirTone.z);
    vec3 air = mix(seen, hazeAsh, airPack) * AirTone.x;
    float airOn = step(0.5, AirFit.x);
    float airShoulder = airOn * (1.0 - clamp(AirFit.w, 0.0, 1.0));
    float airMost = airShoulder * AirFit.z;
    float airReach = max(AirFit.y, 1.0);
    vec3 colour = vec3(0.0);
    float transmittance = 1.0;
    float t = enter;
    float outside = enter;   // the last distance found empty, or -1 once inside
    int steps = int(QualitySteps.x + 0.5);
    int halvings = int(QualitySteps.y + 0.5);
    int frontLight = int(Quality.y + 0.5);
    // Where no depth says what the ray meets (the sky pass; the sky, or terrain drawn by others past the game's own, under
    // a shader pack), the ground known coarsely stops it: past a far village, under the hills, nothing of the current
    // behind them is laid over them.
    // Only where something draws terrain past the game's own (Distant Horizons): without it nothing stands there but the
    // game's fog and the sky, and a current cut along hills no one sees hung in the air, its foot missing.
    bool blind = far >= 59.0 && !skyKnown && FarTerrain > 0.5;
    // Where the ray ends on terrain the ground is that terrain's for its last stretch (shapeAt), whatever the coarse
    // ground says further back. A stride worked out from the coarse ground, a hundred blocks under a cone's flank,
    // carried the march clean past that stretch: the current was never found lying on the far flank it ran down, and
    // the flank stood bare until the game's own chunks came into view. The march now always lands a sample in it.
    float lastStretch = hitKnown ? leave - 45.0 / UnitBlocks : 1.0e9;
    for (int i = 0; i < steps && t < leave; i++) {
        vec3 p = Eye + ray * t;
        float e, lowWeight, groundY, size;
        float sd = shapeAt(p, e, lowWeight, groundY, size);
        // Only past the game's own terrain: nearer, a sky pixel is itself proof the ray clears the ground.
        if (blind && t > Reach * 0.9 && p.y < 800.0 / UnitBlocks
                && p.y < groundY - (6.0 + t * UnitBlocks * 0.008) / UnitBlocks) break;
        // Empty air: stride on by about the distance to the nearest lobe.
        float reachOut = lobeReach(size);
        if (sd < -reachOut - 0.02) {
            float on = t + max((-sd - reachOut) * 0.7, 0.008);
            t = t < lastStretch && on > lastStretch ? lastStretch : on;
            outside = t;
            continue;
        }
        // Fine close by, where a slice of a dense cloud would show as a flat sheet; coarser far off.
        float stride = clamp(0.002 + t * 0.0055, 0.004, 0.07) * mix(1.6, 1.0, Detail) * Quality.x;
        // The last step stops at what the ray meets: a sample past a wall a few blocks off (a cave's, a room's) drew
        // the ash outside on the wall, over everything above the horizon.
        float seg = min(stride, leave - t);
        float at = t + seg * jitter;
        p = Eye + ray * at;
        // Nothing under the ground: in a cave the rays reach no ash through the rock, and under a pack, whose depth
        // need not be the terrain's, the ground current does not spread over the hills it runs behind.
        if (skyOpenUnderLeaves(p) < 0.5) {
            outside = at;
            t += stride;
            continue;
        }
        sd = shapeAt(p, e, lowWeight, groundY, size);
        for (int k = 0; k < 4; k++) {
            if (waveA[k] > 0.0 && waveT[k] <= at) {
                colour += waveC[k] * waveA[k] * transmittance;
                transmittance *= 1.0 - waveA[k];
                waveA[k] = 0.0;
            }
        }
        float fire, shell;
        // The smallest lobes and finest billows near enough to show, and only while the eye still sees through to
        // the sample: deeper in they would change a shade hidden under the samples in front of it.
        int quality = at < Quality.z && transmittance > 0.35 ? 2 : 1;
        flowNow = flowAt(p, lowWeight);
        warpNow = warpAt(p);
        // The angle a pixel of the ash's picture spans, about, times the distance.
        footprint = at * 2.0 * RayScale.y / max(HalfSize.y, 1.0);
        float d = density(p, sd, size, e, lowWeight, groundY, quality, fire, shell);
        if (d <= 0.0) {
            // In the lobes' reach but outside them: on by about the distance to their surface.
            outside = at;
            float ahead = -shell > 3.0 * stride ? -shell * 0.6 : stride;
            float on = t + ahead;
            t = t < lastStretch && on > lastStretch ? lastStretch : on;
            continue;
        }
        if (outside >= 0.0) {
            // Just in from outside: the surface lies between the last empty sample and this one. Found by halving, so
            // an opaque cloud's edge is where it is and not where a step happened to land (which drew it in rings).
            float lo = outside, hi = at;
            for (int b = 0; b < halvings; b++) {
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
            // The steps on in from the surface just found, not from where this pixel's steps happened to fall: each
            // pixel then reads its colour the same depth under the surface as its neighbours, where before the
            // second sample lay anywhere from nothing to two steps in, lit or dark by chance, and drew a stipple of
            // dark dots and contour lines over the near ash.
            t = at - stride * jitter;
        }
        if (d > 0.01) {
            // What this sample's own shape and lobes left behind, read before the light's steps overwrite it.
            float open = lobeOpen;
            float umbrellaShare = shapeUmbrella, ventShare = shapeVent, under = umbrellaUnder;
            // The front samples, the ones the eye sees, step to the sun three times (two inside a lobe's size);
            // the deeper ones, mostly hidden already, fewer.
            float depth = sunDepth(p, transmittance > 0.6 ? frontLight : transmittance > 0.3 ? 2 : 1, shell);
            vec2 shaded = underUmbrella(p);
            // The light through the ash keeps its own, softer extinction: thick enough to shade, not to blacken. A
            // crease loses a little of the sun's light too, the share scattered on into it from the lobes round it.
            float sun = 0.85 * (exp(-depth * 36.0) + 0.32 * exp(-depth * 5.2)) * (1.0 - shaded.x) * mix(1.0, open, 0.2);
            float powder = 1.0 - 0.45 * exp(-d * 3.0);
            vec3 sky = mix(SkyColor, vec3(dot(SkyColor, vec3(0.3333))), 0.5);
            // The sky's light comes from above and all round: less into the creases between lobes, and little onto
            // the umbrella's underside, which looks down on the dark ground and its own ash.
            float skyShare = (0.34 + 0.5 * sat(0.25 + 0.25 * p.y)) * (1.0 - shaded.y)
                    * mix(1.0, open, 0.7) * (1.0 - 0.55 * under * umbrellaShare);
            vec3 ambient = sky * skyShare + vec3(0.045, 0.042, 0.04) * (0.5 + 0.5 * open);
            vec3 albedo = ashColour(p, lowWeight, ventShare, umbrellaShare, under, groundY);
            // The current's low body, kilometres off: dense ash in its own shade, darker than the sunlit lobes over
            // it. Lit as the column is, its brown came out much as light as the far land round it under the ash fog,
            // and the current could hardly be told from the terrain it ran over. Near the eye, as it was.
            float body = lowWeight * (1.0 - smoothstep(0.02, 0.15, p.y - groundY)) * smoothstep(1.0, 5.0, at);
            albedo *= 1.0 - 0.22 * body;
            vec3 c = albedo * (SunColor * sun * phase * powder + ambient) + FIRE * fire;
            // Lit from below by the fire at the vents: close round them, and by day hardly at all; after dark the glow
            // climbs a little higher up the column.
            c += vec3(1.0, 0.42, 0.14) * Clock.w * 0.35 * exp(-max(p.y, 0.0) / (0.5 + 0.35 * nightness))
                    * ventNear(p.xz) * (0.25 + 0.75 * nightness) * albedo;
            if (sheet > 0.03) {
                // The cloud's own side lit by the stroke: the lobes that face it, out to some hundreds of blocks.
                vec3 away = p - strikeAt;
                c += vec3(0.62, 0.72, 1.1) * (0.35 + albedo) * sheet * 2.2 * (0.45 + 0.55 * open) / (1.0 + dot(away, away) * 1.6);
            }
            if (bolt > 0.05 && abs(p.y - strikeY) < 0.7) {
                float bend = (hash31(vec3(floor(p.y * 9.0), strikeBurst, Seed)) - 0.5) * 0.12;
                float off = length(p.xz - strike - vec2(bend, bend * 0.4));
                c += vec3(0.65, 0.74, 1.15) * bolt * (exp(-7.0 * off) + 2.6 * exp(-30.0 * off))
                        * (1.0 - smoothstep(0.3, 0.7, abs(p.y - strikeY)));
            }
            // Air between: far cloud fades into the haze, the game's own fog colour once it is known (so the far
            // cloud greys as the far terrain does, warm at sunset, dark in rain), and under a fog closing in it is
            // lost in that fog as the terrain is.
            // The current's low body takes less of the haze. The haze is the ash fog's own colour, the one Distant
            // Horizons' fog lays on the far terrain behind it, and at fifteen kilometres the current was more than
            // half that colour: by day it stood on the land with nothing to tell the two apart. Its low body hazes
            // at a little over half the rate (the lofting clouds over it as the rest of the cloud), so it keeps its
            // own darker brown against the fogged land. A real fog closing in (gameFog) covers it as before.
            float hazeRate = 0.00006 * (1.0 - 0.45 * lowWeight * (1.0 - smoothstep(0.15, 0.5, p.y - groundY)));
            c = mix(c, haze, max(1.0 - exp(-at * UnitBlocks * hazeRate), gameFog(at)));
            if (airOn > 0.5) {
                // Under PMWeather: the air round the cloud lies in front of it too. A soft shoulder first, so
                // the sunlit crowns no longer clip to white where the weather's own clouds top out well under it; then
                // the far cloud taken toward that air by its distance. The fire's own share keeps three fifths of its
                // colour, as the bombs' glow does in the haze (PuffHaze), and is not put through the shoulder. From
                // inside the ash neither is done (airShoulder, airMost): the view from in or under the column is as it was.
                float hot = sat(fire * 2.0);
                vec3 soft = c / (1.0 + 0.6 * max(c - 0.7, vec3(0.0)));
                c = mix(c, mix(soft, c, hot), airShoulder);
                float airShare = airMost * (1.0 - exp(-at * UnitBlocks / airReach));
                // Under a shader pack a little greyer as well, by the same share (AirTone.y; 0 otherwise, no change).
                c = mix(c, vec3(dot(c, vec3(0.2126, 0.7152, 0.0722))), AirTone.y * airShare * (1.0 - hot));
                c = mix(c, air, airShare * (1.0 - 0.6 * hot));
            }
            float alpha = 1.0 - exp(-d * SIGMA * seg);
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
    vec3 toVent = vec3(0.0, 0.15 - VentDrop, 0.0) - Eye;
    float along = dot(toVent, ray);
    float off = length(cross(normalize(toVent + vec3(0.00001)), ray));
    float glare = along > 0.0 && along < far
            ? Clock.z * (0.9 * exp(-off * off * 120.0) + 0.45 * exp(-off * off * 15.0)) : 0.0;
    float white = Clock.z * Clock.z * (1.0 - smoothstep(3.0, 14.0, length(Eye))) * 0.95;
    // Away from daylight the air round the vent's foot glows with the fire: a red haze over it, wide and low.
    float dark = 1.0 - sat(dot(SunColor, vec3(0.33)) * 1.6);

    if (along > 0.0 && along < far + GlowSlack && Clock.w > 0.0) {
        vec3 foot = vec3(0.0, 0.03 - VentDrop, 0.0) - Eye;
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
