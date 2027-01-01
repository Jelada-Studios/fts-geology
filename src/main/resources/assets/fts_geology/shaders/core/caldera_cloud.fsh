#version 150

// The caldera preview's ash: one volume in world space, marched per pixel. Distances are in units of 1000 blocks,
// measured from the vent at the ground. What is in it, in the order it comes:
//  - vents opening one after another along the ring fracture, dark columns with fire bursting in them;
//  - the main column, a heap of rounded lobes climbing to Shape.x, lit orange at its foot;
//  - the umbrella, spreading sideways at the level where the column is no lighter than the air (NEUTRAL);
//  - the pyroclastic current, a low wall running out over the ground to the ellipse Shape.yz, or down the valleys and
//    round the hills as the server runs it (CurrentRun), glowing at its front, with clouds lofting off it behind the front;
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
                        // only a stroke of lightning's light (under a shader pack); 5: after the level, only what
                        // stands behind glass, water or ice and in front of the terrain or sky behind them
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
// How dark it is for the fire's glow (0 at clear noon, 1 at night, a storm a little), and the rain (EruptionLight).
uniform vec2 LightState;
// The ring's vents in the order they open (CalderaScene.ring, round 340), each x z, its column's top and its foot's
// width, units; how long each has been open, seconds, four to a vec4; and how many of them are open, the first
// OpenVents: every loop over the vents stops there, so the closed ones cost nothing.
uniform vec4 Vent0;
uniform vec4 Vent1;
uniform vec4 Vent2;
uniform vec4 Vent3;
uniform vec4 Vent4;
uniform vec4 Vent5;
uniform vec4 Vent6;
uniform vec4 Vent7;
uniform vec4 Vent8;
uniform vec4 Vent9;
uniform vec4 Vent10;
uniform vec4 Vent11;
uniform vec4 VentAgeA;
uniform vec4 VentAgeB;
uniform vec4 VentAgeC;
uniform int OpenVents;
// How much wider the ring's columns stand at the ring's climax (CalderaScene.climax): 1 before it.
uniform float RingWide;
// Which of the open vents are the ring's later ones, between the first four (a bit for each, in the order above).
uniform int FillMask;
// The open vents' least and greatest distance from the middle, units, their tallest top and their widest foot: how far
// out from the ring's band a sample lies, so that away from it the vents are not worked out one by one (ringBounds).
uniform vec4 RingSpan;
uniform float Reach;     // how far the game draws its own terrain; past it (Distant Horizons) no depth is known
// The current over the land (ClientCurrentField): where it first comes over each place, in shares of its full reach
// (CurrentRunout), with how steep that rises there and at the most on the way to any other place; and how much sooner a
// valley's floor near the viewer is reached and later a ridge's back. CurrentRun: from the current's own frame, units,
// to the field's texture, its full reach over its reach now, 1 where there is a field (0: the ellipse). CurrentDip: the
// vent's place in the second texture, x and z, texture lengths to a unit; and how far out from the vent the current has
// come at most, units.
uniform sampler2D CurrentField;
uniform sampler2D CurrentDips;
uniform vec4 CurrentRun;
uniform vec4 CurrentDip;
uniform vec2 CurrentTurn; // the current's turn with its caldera: cos, sin (CalderaFallout.inCurrent)
uniform vec2 Linger;
uniform float UnitBlocks;  // blocks to a unit: 1000 for the caldera, fewer for a smaller eruption (EruptionProfile)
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
// The main column as the scene starts (EruptionProfile.columnGrow): the share of its width it has grown to, narrow at the
// start and opening out after the main blast; and 1 once its head may be drawn (from the blast), 0 before.
uniform vec2 ColumnGrow;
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
// The looks drawn the old way, one bit each, to set the old picture beside the new from one build (AshDebug, its mask
// moved down twelve bits): 1 the current's old shape, 2 the hard stop at the terrain, 4 no fill over the fogged terrain,
// 8 the old far foot, 16 the old view from inside, 32 the old ring-vent columns, 64 the old shade on the ground; and
// of the cost levers (round 310) 512 the far samples' light in three steps, 1024 the march on to the last fiftieth; and
// 32768 the colours of round 310's first pass (the sky's light bluer, the ash paler, the fire by day as bright).
uniform int OldLook;
// How deep in the ash the eye stands, 0 to 1, worked out by the client once a frame from its copy of the shapes
// (CalderaSight, as the bombs' sight reads them): every pixel read the shapes at the eye for it before.
uniform float EyeInside;
// The sky pass's lever (round 310): what the level's depth after its entities last frame (opaque terrain and
// entities, not glass, water or the game's clouds) came to for each texel of the ash's picture (caldera_skymask.fsh:
// 0 where any pixel under it saw the sky, else how near its nearest terrain stood), with that frame's turn of the
// view and its projection, so a ray can be found on it; and LastSky: on (x 1), how far round a ray its terrain must
// reach (texels of the ash's picture), how far the eye has gone since (blocks), and the nearest terrain that counts
// (blocks).
uniform sampler2D LastDepth;
uniform mat4 LastView;
uniform vec4 LastSky;
// Pass 5, behind the see-through (ClientCalderaPreview.behindSeeThrough): SceneDepth is then the level's depth before
// its see-through blocks were drawn, NearDepth the depth after them; SkyBehind 1 where no other pass lays the ash on
// the sky behind them (with PMWeather), so the ray goes on to the sky there. Where the game's depth behind them is
// the sky, Distant Horizons' far terrain (DhDepth) is where the ray ends, if it drew any there.
// Pass 2 (a shader pack) has no such depth: NearDepth is then the pack's own picture before the ash, a quarter of the
// screen across with its smaller levels (ClientCalderaPreview.keepSceneKey), for how far its fog has taken the land
// (packLandFog); not to be had where LandFogEnd.x is under 0.
uniform sampler2D NearDepth;
uniform float SkyBehind;
// The haze that lies on the drawn land (ClientCalderaPreview.setLandFog), by the distance across from the eye: where it
// starts, over how far it thickens, the least and the most of it; how dense it is, how it thickens (0 straight, 1 by a
// falling exponential, 2 by its square, as Distant Horizons names them), and how far off the last of the land is drawn.
// Units; LandFogEnd.z 0: not known, none.
uniform vec4 LandFog;
uniform vec3 LandFogEnd;
out vec4 fragColor;

// Whether the open vent i is one of the ring's later ones, between the first four (FillMask).
bool isFill(int i) {
    return ((FillMask >> i) & 1) != 0;
}

// Whether a look is drawn the old way (OldLook).
bool old(int bit) {
    return (OldLook & bit) != 0;
}

const float NEUTRAL = 2.7;   // the umbrella's level
const float RING = 0.9;      // the ring fracture's radius, where the first vents open
const float BASE = 0.30;     // the main column's radius at the ground
const int VENTS = 12;      // at most (CalderaScene.RING_MOST)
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
// How much of the last shapeAt's sample is one of the ring's later vents' columns (FillMask): those are marched more
// cheaply, a step to the sun and no smallest lobes.
float shapeFill;
// The band round the middle the ring's columns stand in, at most (ringBounds): its inner and outer radius, the tallest
// top, the widest column, and how far out from that the lobes reach.
float ringLo = 0.0;
float ringHi = 0.0;
float ringTop = 0.0;
float ringCol = 0.0;
float ringClear = 0.0;
// The upright columns' tops, worked out once a pixel (ringBounds), and how much wider they have grown since the blast;
// and how far the wind's drift can shift a column's middle for each unit it climbs (ringBounds).
float ringTops[VENTS];
float ringWiden = 0.0;
float ringLeanOut = 0.0;
float umbrellaUnder;
// And how far out to the umbrella's rim the point sits by its outline (1 on the rim, 10 with no umbrella), for the
// thinning of the ash at the rim's outermost edge (density).
float umbrellaEdge;
// Half the width of the box the march stands in (main), units: the ash fades out a little inside its faces (density),
// so where the box cuts a cloud there is no hard straight line.
float boxReach = 1.0e9;
// How far the columns reach down under their vents, units (main): none, but for a column whose foot stands past the
// game's own terrain with no land drawn there (no Distant Horizons), where it goes on down behind the horizon's haze
// to the near hills that hide it, rather than ending over the haze band with nothing under it. And the level under
// which the ground current is left out then (its old floor): it is not drawn under the far hills it runs behind.
float footDrop = 0.0;
float surgeFloor = -1.0e9;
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
    vec4 texel = texelFetch(SurfaceMask, ivec2(cell), 0);
    float top = floor(texel.r * 255.0 + 0.5) + 256.0 * floor(texel.g * 255.0 + 0.5);
    if (top < 1.0) return coarse;
    // The ground itself, under any canopy of leaves (the mask's blue: how far the leaves stand over it), so the current
    // runs over the forest floor and through the trees, not on their crowns.
    top -= floor(texel.b * 255.0 + 0.5);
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

// The vents along the ring, from the client (CalderaScene.ring), so its bombs fly out of the same places.
vec4 ventData(int i) {
    if (i < 4) return i == 0 ? Vent0 : i == 1 ? Vent1 : i == 2 ? Vent2 : Vent3;
    if (i < 8) return i == 4 ? Vent4 : i == 5 ? Vent5 : i == 6 ? Vent6 : Vent7;
    return i == 8 ? Vent8 : i == 9 ? Vent9 : i == 10 ? Vent10 : Vent11;
}

vec2 ventAt(int i) {
    return ventData(i).xy;
}

// Seconds since vent i opened, as the fracture unzipped round the ring to it (CalderaScene.unzip); below 0 before.
float ventAge(int i) {
    return i < 4 ? VentAgeA[i] : i < 8 ? VentAgeB[i - 4] : VentAgeC[i - 8];
}

// The top of ring vent i's upright column (ventShape's old way): fast at first, then slower; lower for the ring's
// later vents, between the first four (when they are drawn smaller).
float uprightTop(int i) {
    float top = 0.05 + 1.25 * (1.0 - exp(-ventAge(i) / 14.0)) + 0.5 * sat(Clock.y / 90.0);
    if (isFill(i)) top *= 0.7;
    return top;
}

// The middle of ring vent i's column at height y (units): over the vent at its foot, leaning in to the main column
// higher up (by up to some half of the way, from two hundred blocks up to fourteen hundred), and carried by the wind.
vec2 ventCentre(int i, float y) {
    return mix(ventAt(i), vec2(0.0), 0.55 * smoothstep(0.2, 1.4, y)) + Drift * pow(y / 3.5, 2.0) * 0.5;
}

// Each shape: positive inside, about the distance to its edge; size is how big it is there, for how deep its lobes go.
float ventShape(vec3 p, int i, out float size) {
    size = 0.1;
    vec4 vent = ventData(i);
    if (vent.z <= 0.0) return -10.0;
    // Fast at first, then slower (CalderaScene.ventTop, worked out by the client for each vent).
    float top = vent.z;
    if (old(32)) {
        float age = ventAge(i);
        top = uprightTop(i);
        // The ring's later vents' columns, between the first four, a fifth narrower and some two thirds as tall
        // (uprightTop): they join the first four's into a curtain low down, and cost less (round 341).
        bool small = isFill(i);
        float y0 = clamp(p.y, 0.0, top);
        vec2 c = ventAt(i) + Drift * pow(y0 / 3.5, 2.0) * 0.5;
        float r = (0.05 + 0.09 * y0 + 0.12 * smoothstep(top - 0.4, top, y0) + 0.06 * sat(Clock.y / 120.0)) * Linger.x;
        if (small) r *= 0.8;
        size = r;
        return r - length(vec3(p.x - c.x, (p.y - y0) * 1.25, p.z - c.y));
    }
    // Down past the vent where the far foot goes on behind the haze (footDrop), as wide as at the vent.
    float yd = clamp(p.y, -footDrop, top);
    float yc = max(yd, 0.0);
    // Leaning in towards the main column as it climbs and widening faster, so that some way up the ring's columns
    // merge with each other and with it into one curtain, as the fountains along a ring fracture do; as four
    // straight columns of their own they stood as a row of smokestacks.
    // Its foot widening as it has been open longer (CalderaScene.ventFoot), and the whole ring's columns wider still
    // at its climax (RingWide), so that once the ring has closed they stand as one curtain round the caldera.
    vec2 c = ventCentre(i, yc);
    float r = (vent.w + 0.14 * yc + 0.12 * smoothstep(top - 0.4, top, yc)) * RingWide * Linger.x;
    // Lobes up to some seventy blocks deep, whatever the column's own width: with lobes as small as the column the
    // columns came out as smooth capsules. Over the throat's lowest stretch the floor eases in, so the column still
    // stands on its vent and does not break up into heaps there.
    size = max(r, 0.12 * smoothstep(0.0, 0.15, yc));
    return r - length(vec3(p.x - c.x, (p.y - yd) * 1.1, p.z - c.y));
}

float columnShape(vec3 p, out float size) {
    size = 0.3;
    float top = Shape.x;
    if (top <= 0.0) return -10.0;
    // From the vent, wherever it stands now (down in a blown summit's bowl), to the top.
    float yc = clamp(p.y, -VentDrop - footDrop, top);
    float k = max(yc, 0.0) / 4.0;
    vec2 c = Drift * k * k * 0.5;
    // A wide head while it climbs, gone into the umbrella once that spreads; none before the main blast, while the vent
    // is still clearing (ColumnGrow.y).
    float head = (1.0 - smoothstep(0.2, 1.2, Shape.w)) * smoothstep(top - 1.0, top, yc) * 0.5 * ColumnGrow.y;
    // Over the vent: a narrow jet first, if it has one, widening by three fifths up to its top; then the convecting
    // column widening steadily (the caldera's: no jet, BASE + 0.15 a unit up).
    float h = max(yc + VentDrop, 0.0);
    // A jet has no head: the head is the convecting column's. While a summit's column was still no taller than its
    // jet the head took in all of it, and the first smoke stood over the summit as a ball three times the crater's
    // width instead of coming up out of the crater.
    if (JetTop > 0.0) head *= smoothstep(JetTop, JetTop + 1.0, h);
    float jet = JetTop > 0.0 ? ColumnBase * 0.6 * min(h, JetTop) / JetTop : 0.0;
    // Narrow as the scene starts, widening to the blast and opening out after it (ColumnGrow.x).
    float r = (ColumnBase + jet + 0.15 * max(h - JetTop, 0.0)) * (1.0 + head) * Linger.x * ColumnGrow.x;
    size = r;
    // And its lobes are small ones, a third as deep as the column's over it: a gas thrust, not a billowing cloud.
    if (JetTop > 0.0) size = r * mix(0.35, 1.0, smoothstep(0.6 * JetTop, 1.4 * JetTop, h));
    float d = r - length(vec3(p.x - c.x, (p.y - yc) * 1.15, p.z - c.y));
    // A jet stands on its crater's floor: flat there, not a round cap hanging under the vent.
    if (JetTop > 0.0) d = min(d, p.y + VentDrop + footDrop);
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

// How far out the lobes can push a surface of this size.
float lobeReach(float size) {
    return 0.55 * min(0.6 / LobeScale, size * 0.8) + 0.65 * min(0.25 / LobeScale, size * 0.8) + 0.06 / LobeScale;
}

// What the last read of the current (surgeShape) found, for how far the march may stride there (strideOver): whether
// there was any to read, how far out the place lies, how fast that can change with the way gone (a unit) and by how
// much more a valley or a ridge may move it, and the height over the ground.
bool surgeRead = false;
float surgeOut = 10.0;
float surgeRise = 1.0;
vec2 surgeDips = vec2(1.0);
float surgeOver = 10.0;
// How many more strides of this ray may be held short (strideOver), and whether the last one was.
int heldLeft = 0;
bool held = false;

// How far the march may go on from where the current was last read without passing over any of it: way, or less, down
// to least. The current's own measure (surgeShape) is no distance: a place just past its front stands as far from it
// as it stands over the ground there, though the front itself, hundreds of blocks tall, may be right ahead. From beside
// the current or just over it the march stepped over its first billows and came to itself deep in its shade: the near
// ash was gone, a dark smooth patch in its place. A stride is taken only if all the ground it can lead over lies out
// past the front, or the current can nowhere on that ground reach up to the ray; else half of it is tried.
//
// Only so many strides of a ray are held short (heldLeft), and they come on top of the march's own number (main): a ray
// skimming the whole current spent all it had there and never reached the column and the cloud's roof behind it.
float strideOver(float way, float least) {
    held = false;
    if (!surgeRead || heldLeft <= 0) return way;
    float whole = way;
    for (int k = 0; k < 4 && way > least; k++) {
        float nearest = (surgeOut - surgeRise * way) * surgeDips.x;
        if (nearest >= 1.0) break;
        float furthest = min((surgeOut + surgeRise * way) * surgeDips.y, 1.0);
        float most = (0.06 + 0.27 * smoothstep(0.55, 0.97, furthest) + 0.08 * sat(Shape.y / 2.0)
                + 0.55 * smoothstep(0.25, 0.7, furthest) * sat(Shape.y / 1.5)) * Linger.y;
        if (surgeOver - 0.7 * way > most + 0.5 * lobeReach(most)) break;
        way *= 0.5;
        held = true;
    }
    if (held) heldLeft--;
    return min(max(way, least), whole);
}

float surgeShape(vec3 p, float ground, out float e, out float size) {
    e = 10.0;
    size = 0.2;
    surgeRead = false;
    if (Shape.y <= 0.02 || Linger.y <= 0.02) return -10.0;
    // In the caldera's own frame: its long way along the caldera's, as the server's sweep reads it.
    vec2 q = vec2(p.x * CurrentTurn.x - p.z * CurrentTurn.y, p.x * CurrentTurn.y + p.z * CurrentTurn.x);
    float h = p.y - ground;
    bool overLand = CurrentRun.w > 0.5;
    // Units to the front for each share of the reach a place lies off it: fewer where the front stands steep.
    float across = min(Shape.y, Shape.z);
    float shoulder;
    if (overLand) {
        // Well over the current's highest clouds (0.96): nothing of it to read, only how far down it lies.
        if (h > 1.2) return 0.96 - h;
        vec3 run = textureLod(CurrentField, q * CurrentRun.xy + 0.5, 0.0).rgb;
        float steep = max(run.g, 1.0);
        across /= steep;
        e = run.r * CurrentRun.z * (0.88 + 0.20 * textureLod(CurrentDips, p.zx * CurrentDip.z + CurrentDip.yx, 0.0).r);
        // The lofting clouds step down toward the front over as many blocks as on the ellipse, however steep it stands:
        // by the arrival alone they were a cliff there, its lobes drawn out into a comb. A front still small has them
        // step down over more of its way: its share of so short a reach is too few blocks for their height. And they
        // go by the slope's own arrival, not the valley's in it: let up by the valley's floor alone, they stood over
        // its tongue as one tall dark pillar with upright sides.
        float even = max(e, run.r * CurrentRun.z);
        float gentler = steep * max(1.0, 1.6 / min(Shape.y, Shape.z));
        shoulder = 1.0 - (1.0 - even) / mix(1.0, gentler, smoothstep(0.5, 0.8, even));
        surgeOut = min(run.r, 1.5) * CurrentRun.z;
        surgeRise = run.b / min(Shape.y, Shape.z);
        surgeDips = vec2(0.88, 1.08);
    } else {
        e = length(q / Shape.yz);
        shoulder = e;
        surgeOut = e;
        surgeRise = 1.0 / across;
        surgeDips = vec2(1.0);
    }
    surgeRead = true;
    surgeOver = h;
    // Too far over the highest the current can stand this far out, or too far out past its end, for any lobe to reach p:
    // how far, at the least, and the noise is not read for it. Most of the march's way lies in such air.
    if (!old(1)) {
        float steep = overLand && e > 1.0 ? 1.0 : 4.0;
        float side = (1.0 - e) * across * steep;
        float most = (0.06 + 0.27 * smoothstep(0.55, 0.97, e) + 0.08 * sat(Shape.y / 2.0)
                + 0.55 * smoothstep(0.25, 0.7, e) * sat(Shape.y / 1.5)) * Linger.y;
        size = max(most, 0.1);
        float clear = lobeReach(size) + 0.03;
        if (h > most + clear || side < -clear) return min(most - h, side);
    }
    // Clouds lofting off the hot current behind its front: a round hump over each cell of cellular noise, so each
    // rises as a separate rounded thermal. (Read as plateaus of the billow noise they stood up as tall smooth-sided
    // tents near the eye.) The same read gives the front its own heads, taller and lower along it: a front of one
    // height all round stood up near the eye as one smooth wall.
    vec4 n = smoothNoise(vec3(p.x * 0.45, Seed + 0.5, p.z * 0.45), Quality.w);
    float loft = dome(n.b, 0.75);
    float wall = 0.06 + 0.20 * smoothstep(0.55, 0.97, e) * (0.45 + 0.9 * smoothstep(0.2, 0.7, n.g))
            + 0.08 * sat(Shape.y / 2.0);
    if (old(1)) {
        float lofting = 0.55 * loft * smoothstep(0.25, 0.7, e) * (1.0 - smoothstep(0.8, 0.97, shoulder)) * sat(Shape.y / 1.5);
        // Sloping down to nothing at the rim, not a cliff; ended, lobes and all, where the server's current ends
        // (CalderaFallout.inCurrent, BURN 1): drawn past it, a village it never reached stood under its rim's sheet.
        float rim = smoothstep(1.0, 0.78, e);
        wall *= Linger.y * rim;
        lofting *= Linger.y;
        size = wall + lofting * 0.5;
        return min(wall + lofting - h, (1.0 - e) * across);
    }
    // The rim's outline lobed in plan: how far out a place reads, pushed in and out by a tenth by the same read of the
    // noise (its red), only towards the rim. The rim and the lofting clouds' fade go by it, so the current's edge runs
    // out in tongues and bays and not along one smooth ellipse.
    // Over the land only ever out: its own front has the tongues and bays, and the server burns the ground up to it.
    float lobesFrom = overLand ? 0.8 : 0.5;
    float er = e + 0.10 * (n.r - lobesFrom) * smoothstep(0.55, 0.9, e);
    // The lofting clouds fade from halfway out to nine tenths. Faded only over the last tenths, they stood up a hundred
    // blocks tall where the current had thirty left, and the current's side was a smooth wall that height.
    float lofting = 0.55 * loft * smoothstep(0.25, 0.7, e) * (1.0 - smoothstep(0.55, 0.90, er + shoulder - e)) * sat(Shape.y / 1.5);
    float rim = smoothstep(1.0, 0.70, er);
    wall *= Linger.y * rim;
    lofting *= Linger.y;
    // The lobes at the rim and the front as deep as a good part of the current's own height, however thin it runs out
    // there: with lobes as small as the rim's thin wall, the rim was smooth, and it broke into no heads and clefts.
    size = max(wall + lofting * 0.5, 0.25 * (0.06 + 0.08 * sat(Shape.y / 2.0)));
    // Its top slopes down to the rim and ends at it (the server's current, BURN 1): nothing of it from 0.97 of the way
    // out on. The rim's guard is loose, four times what it was: it bites only in the last hundredths, where the top is
    // near the ground already. As it was, a vertical cylinder round the ellipse, the side stood as a sheer wall.
    float top = (wall + lofting) * (1.0 - smoothstep(0.97, 1.0, e));
    float loose = overLand && e > 1.0 ? 1.0 : 4.0;
    return min(top - h, (1.0 - e) * across * loose);
}

float dust;     // kept for the albedo below; the wave raises no dust in the volume

// Where this pixel's ray meets the terrain, when its depth is known (the game's own, or Distant Horizons'), units from
// the vent: a smaller eruption's current (a summit's) lies on that surface round it, whatever the coarse ground says,
// so the flanks it runs down are not left clear where the coarse ground lies under them.
bool hitKnown = false;
vec3 hitAt = vec3(0.0);
// Whether this pixel is known to be sky all the way out: the game's depth and the far terrain's both say so.
bool skyKnown = false;

// Set while only what stands at a point is asked for, not how it looks: the steps to the sun and the halvings to a
// surface. No ground is worked out then away from the current, and no fire (density).
bool brief = false;

// Whether the ground is known to lie under this pixel's ray wherever the ray still goes: it ends on terrain whose depth
// is known, or it is the sky pass's, whose ash all terrain is drawn over afterwards. And how far over the ray the
// ground known coarsely stood at the march's sample, units: so much lower the land there must be, at the least.
bool overGround = false;
float landSlip = 0.0;

// All shapes together; lowWeight is how much of it is the current on the ground rather than a column.
float shapeAt(vec3 p, out float e, out float lowWeight, out float ground, out float size) {
    // Whether the current can have a say here: there is one, and p is not further out than it has come.
    bool currentHere = Shape.y > 0.02 && Linger.y > 0.02 && p.y >= surgeFloor;
    if (brief && currentHere) {
        float out0 = CurrentRun.w > 0.5 ? CurrentDip.w : max(Shape.y, Shape.z);
        currentHere = dot(p.xz, p.xz) < (out0 + 0.5) * (out0 + 0.5);
    }
    bool groundHere = p.y < 800.0 / UnitBlocks && (currentHere || !brief);
    ground = groundHere ? groundAt(p.xz) : 0.0;
    if (hitKnown && groundHere) {
        float across = length(p.xz - hitAt.xz) * UnitBlocks;
        ground = mix(ground, max(ground, hitAt.y), 1.0 - smoothstep(40.0, 120.0, across));
    }
    // The coarse ground can stand tens of blocks over the real one (a summit's most of all, so that no current is
    // buried in it). Where the ray itself is proof of that, the land is taken as low as the ray, and as much lower for
    // the steps to the sun and the halvings to the surface round that sample.
    if (overGround && groundHere) {
        if (!brief) landSlip = max(ground - p.y, 0.0);
        ground -= landSlip;
    }
    float s1, s2;
    float column = columnShape(p, s1);
    // The umbrella only where it could be more than the column there: far under it, by the column, it is not worked out
    // (the slab lies within 0.46 of its middle level, 2.7 to 2.85 up).
    float u = 0.46 - max(max(NEUTRAL - p.y, p.y - NEUTRAL - 0.15), 0.0);
    if (u < column - 0.05) {
        s2 = 0.3;
        umbrellaUnder = 0.0;
        umbrellaEdge = 10.0;
    } else {
        u = umbrellaShape(p, s2);
    }
    float high = column;
    size = s1;
    if (u > high) { high = u; size = s2; }
    float vents = -10.0;
    float firstVents = -10.0;
    float fillVents = -10.0;
    // Away from the band the ring's columns stand in, nearer the middle, further out or over their tops, the vents are
    // not worked out one by one: the most any of them could be there stands for them all (it is never less than any
    // of them, so the march's strides over the empty air stay short enough not to step past a column).
    bool nearRing = OpenVents > 0;
    if (nearRing) {
        float most;
        if (old(32)) {
            // Upright columns: their middles at p's height (or at their tops, lower) lie the wind's drift there from
            // their vents; the band's own radii, the drift's change up a column counted against the climb.
            float yc = clamp(p.y, 0.0, ringTop);
            float rho = length(p.xz - Drift * pow(yc / 3.5, 2.0) * 0.5);
            float across = max(max(RingSpan.x - rho, rho - RingSpan.y), 0.0) * 1.25 / (1.25 + ringLeanOut);
            float above = max(p.y - ringTop, 0.0) * 1.25;
            float under = max(-p.y, 0.0) * 1.25;
            most = ringCol - max(across, max(above, under));
        } else {
            float rho = length(p.xz);
            float across = max(max(ringLo - rho, rho - ringHi), 0.0);
            float above = max(p.y - ringTop, 0.0) * 1.1;
            most = ringCol - length(vec2(across, above));
        }
        if (most < -ringClear) {
            nearRing = false;
            vents = most;
            if (most > high) { high = most; size = ringCol; }
        }
    }
    if (nearRing) {
        // What every open vent's column shares at p's height (its lean in and the wind's drift, as ventCentre): worked
        // out once here, not for each of up to twelve vents.
        float y0 = max(p.y, 0.0);
        float lean0 = 1.0 - 0.55 * smoothstep(0.2, 1.4, y0);
        vec2 drift0 = Drift * pow(y0 / 3.5, 2.0) * 0.5;
        float foot0 = 0.12 * smoothstep(0.0, 0.15, y0);
        bool inSpan = !old(32) && p.y >= -footDrop;
        bool upright = old(32);
        for (int i = 0; i < VENTS; i++) {
            if (i >= OpenVents) break;
            float v;
            vec4 vd = ventData(i);
            if (upright) {
                // The upright columns (ventShape's old way) with their tops worked out once a pixel: within a column's
                // height its middle and width at p's height from the above; over or under it, far off, only how far
                // (never less than it is, so no stride steps past it).
                float top = ringTops[i];
                if (p.y >= 0.0 && p.y <= top) {
                    float r = (0.05 + 0.09 * y0 + 0.12 * smoothstep(top - 0.4, top, y0) + ringWiden) * Linger.x;
                    if (isFill(i)) r *= 0.8;
                    s2 = r;
                    v = r - length(p.xz - (vd.xy + drift0));
                } else {
                    float off = p.y > top ? p.y - top : -p.y;
                    float dy = off * 1.25;
                    if (dy > ringCol + ringClear) {
                        v = ringCol - dy;
                        s2 = ringCol;
                    } else {
                        v = ventShape(p, i, s2);
                    }
                }
            } else if (inSpan && p.y <= vd.z) {
                // Within the column's height: ventShape's own sum, its centre and width at p's height from the above.
                float r = (vd.w + 0.14 * y0 + 0.12 * smoothstep(vd.z - 0.4, vd.z, y0)) * RingWide * Linger.x;
                s2 = max(r, foot0);
                v = r - length(p.xz - (vd.xy * lean0 + drift0));
            } else {
                v = ventShape(p, i, s2);
            }
            if (isFill(i)) fillVents = max(fillVents, v);
            else firstVents = max(firstVents, v);
            if (v > high) { high = v; size = s2; }
        }
        vents = max(firstVents, fillVents);
    }
    float low = -10.0;
    e = 10.0;
    surgeRead = false;
    if (currentHere) low = surgeShape(p, ground, e, s2);
    lowWeight = smoothstep(-0.05, 0.05, low - high);
    if (low > high) size = s2;
    shapeUmbrella = smoothstep(-0.05, 0.05, u - max(column, vents));
    shapeVent = smoothstep(-0.05, 0.05, vents - max(column, u));
    shapeFill = smoothstep(-0.05, 0.05, fillVents - max(max(column, u), max(firstVents, low)));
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

// The band the ring's open columns stand in, once a pixel (shapeAt): between the nearest vent's distance from the
// middle and the furthest's, widened by the wind's drift up to the tallest top (and, leaning in, down to under half the
// nearest's distance); the widest any column grows there, and how far its lobes reach out past it.
void ringBounds() {
    if (OpenVents <= 0) return;
    bool upright = old(32);
    float top = RingSpan.z;
    if (upright) {
        top = 0.0;
        for (int i = 0; i < VENTS; i++) {
            if (i >= OpenVents) break;
            ringTops[i] = uprightTop(i);
            top = max(top, ringTops[i]);
        }
        ringWiden = 0.06 * sat(Clock.y / 120.0);
        // d(drift)/dy = Drift * y / 12.25, at most at the tallest top.
        ringLeanOut = length(Drift) * top / 12.25;
    }
    float drift = length(Drift) * pow(top / 3.5, 2.0) * 0.5;
    float nearest = upright ? RingSpan.x : 0.45 * RingSpan.x;
    ringLo = nearest - drift;
    ringHi = RingSpan.y + drift;
    ringTop = top;
    ringCol = upright ? (0.23 + 0.09 * top) * Linger.x : (RingSpan.w + 0.14 * top + 0.12) * RingWide * Linger.x;
    ringClear = lobeReach(ringCol) + 0.05;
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
                * smoothstep(0.0, 15.0 / UnitBlocks, sd) * smoothstep(0.5, 2.0, length(p - Eye))
                // Not where the land lies lower than it is known: that is no foot, but some way up the current's side.
                * (1.0 - smoothstep(0.0, 20.0 / UnitBlocks, landSlip));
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
    // The current's lobes at the rim are deep now (surgeShape's least size) and could push it out past where the
    // server's current ends (BURN 1): thinned to nothing over the last two hundredths, it never reaches past.
    if (!old(1)) d *= 1.0 - lowWeight * smoothstep(0.98, 1.0, e);
    if (quality <= 0 || brief || d <= 0.0) return d;

    // Where the fire shows through: only low down, where there is fire to show.
    float pocket = 0.0;
    if (p.y < 1.1) {
        float swirl = flowChannel(1, p * 0.8 + vec3(0.5, Seed, 0.2), flow * 0.8, level, 3, SWIRL_MEAN);
        pocket = smoothstep(0.5, 0.8, swirl);
    }
    float h = max(p.y - ground, 0.0) + landSlip;
    float foot = exp(-max(p.y + VentDrop, 0.0) / 0.15) * (1.0 - lowWeight);
    // At the current's front, not out past it.
    float front = smoothstep(0.88, 1.0, e) * (1.0 - smoothstep(1.0, 1.08, e)) * exp(-h / 0.025) * lowWeight;
    float ignite = Clock.y > 0.0 ? exp(-Clock.y / 4.5) * exp(-max(p.y, 0.0) / 0.7) : 0.0;
    bool oldInside = old(16);
    // By daylight the blast's fire is a glow inside the jet, not an orange fireball the size of the column filling
    // the view: outside the jet it shows a quarter as much by day.
    // A tenth by day since round 310's second pass (a quarter in its first, 32768): from inside the column's foot at
    // the blast the whole view was a saturated orange-red, read as fire.
    float igniteDay = old(32768) ? 0.25 : 0.1;
    if (!oldInside) ignite *= mix(1.0, igniteDay + (1.0 - igniteDay) * nightness,
            smoothstep(JetTop - VentDrop, JetTop - VentDrop + 0.02, p.y));
    // By day the current's front is dark ash, its glow seen only as the light goes; the foot's fire likewise less.
    float frontDay = oldInside ? 0.12 : 0.04;
    fire = (Clock.w * (foot * 0.75 * pocket * (0.45 + 0.55 * nightness)
            + front * (0.2 + 0.6 * pocket) * (frontDay + (1.0 - frontDay) * nightness)) + 1.4 * ignite) * (1.0 - dust);
    bool oldVents = old(32);
    for (int i = 0; i < VENTS; i++) {
        if (i >= OpenVents) break;
        float vage = ventAge(i);
        if (vage <= 0.0) continue;
        vec2 v = ventAt(i);
        // Its burst's ball and its throat glow within some six hundred blocks of it, no farther up than its burst
        // goes: past that what they add is under a hundredth, and with up to twelve vents they are not worked out.
        if (p.y > 1.2 || dot(p.xz - v, p.xz - v) > 0.5) continue;
        // A burst of fire every few seconds, somewhere up the vent's column.
        float clock = vage * 0.35 + hash31(vec3(float(i), Seed, 5.0));
        float burst = exp(-fract(clock) * 5.0);
        float burstY = (0.15 + 0.6 * hash31(vec3(floor(clock), float(i), Seed))) * sat(vage / 10.0);
        // In the column where it leans at the burst's height (ventCentre), not on the vent's own upright.
        vec2 bc = oldVents ? v : ventCentre(i, burstY);
        float ball = exp(-length(vec3(p.x - bc.x, (p.y - burstY) * 0.8, p.z - bc.y)) / 0.07);
        float throat = exp(-max(p.y, 0.0) / 0.08) * exp(-length(p.xz - v) / 0.08);
        fire += (0.9 * throat + 1.6 * burst * ball) * smoothstep(0.0, 2.0, vage) * (0.4 + 0.6 * pocket)
                * (0.55 + 0.45 * nightness);
    }
    // No fire down the far foot's reach under the vents (footDrop): there it is only the column's ash in the haze.
    if (footDrop > 0.0) fire *= smoothstep(-0.03, 0.0, p.y + VentDrop);
    return d;
}

// How near xz is to a vent's own mouth, 1 on one: fifteen hundredths of a unit round the main vent (a
// hundred and fifty blocks at the caldera's), a tenth round each of the ring's that have opened. The fire by day keeps
// to there.
float ventMouth(vec2 xz) {
    float near = exp(-length(xz) / 0.15);
    for (int i = 0; i < VENTS; i++) {
        if (i >= OpenVents) break;
        float d = length(xz - ventAt(i));
        if (ventAge(i) > 0.0 && d < 0.7) near = max(near, exp(-d / 0.1));
    }
    return near;
}

// How near xz is to a vent that has opened, 1 on one: the main vent at the middle, the ring's vents smaller.
float ventNear(vec2 xz) {
    float near = exp(-length(xz) / 0.45);
    for (int i = 0; i < VENTS; i++) {
        if (i >= OpenVents) break;
        float d = length(xz - ventAt(i));
        if (ventAge(i) > 0.0 && d < 1.6) near = max(near, exp(-d / 0.25));
    }
    return near;
}

// The ash's own colour. A Plinian column is dark brown-grey low down, where the ash is coarse and thick and the vents
// throw out rock; the fine ash that spreads in the umbrella is a paler grey, its underside darker; the current on the
// ground is brown, the clouds lofting off it greyer as they rise.
vec3 ashColour(vec3 p, float lowWeight, float vent, float umbrella, float under, float ground) {
    // A little darker and warmer than round 310's first pass (old 32768): lit by the sun from the side, the column and
    // the umbrella came out pale lilac-white from two kilometres off, an ordinary cloud's colours.
    bool first = old(32768);
    vec3 column = first ? mix(vec3(0.42, 0.36, 0.31), vec3(0.55, 0.52, 0.49), smoothstep(0.1, 2.6, p.y))
            : mix(vec3(0.40, 0.34, 0.29), vec3(0.48, 0.45, 0.41), smoothstep(0.1, 2.6, p.y));
    column *= 1.0 - 0.12 * vent;
    vec3 spread = first ? mix(vec3(0.58, 0.56, 0.53), vec3(0.52, 0.49, 0.46), under)
            : mix(vec3(0.50, 0.47, 0.43), vec3(0.44, 0.41, 0.37), under);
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
    brief = true;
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
    brief = false;
    return depth;
}

// Whether this ray, in the sky pass, met terrain last frame all round it: there the terrain drawn after the sky pass
// covers whatever ash the march would lay, and the march is spared (on the level's own terrain, a fifth of the screen
// and more from high up). Last frame's screen place is found by its turn of the view, so turning the head keeps it
// right; a margin of a few of the ash's texels round the ray keeps the smoothing at a silhouette's edge fed. Every
// texel of that margin is read, and each stands for all the depth under it (caldera_skymask.fsh): with nine points
// read from the depth itself, a slit of sky between them (leaves, grass on a ridge, a fence) was left out and showed
// no ash. Terrain near enough to the eye to have shifted on the screen since, as the eye moved, does not count, nor
// anything within a couple of dozen blocks (a mob, a falling block may have moved itself).
bool coveredLastFrame(vec3 ray) {
    vec4 clip = LastView * vec4(ray * 1000.0, 1.0);
    if (clip.w <= 1.0e-4) return false;
    vec2 uv = clip.xy / clip.w * 0.5 + 0.5;
    ivec2 size = textureSize(LastDepth, 0);
    ivec2 at = ivec2(floor(uv * vec2(size)));
    int reach = int(ceil(LastSky.y));
    if (at.x - reach < 0 || at.y - reach < 0 || at.x + reach >= size.x || at.y + reach >= size.y) return false;
    // The angle an ash texel spans, about; the eye's move may shift the terrain by a little over one.
    float perTexel = 2.0 * RayScale.y / max(HalfSize.y, 1.0);
    float nearest = max(LastSky.w, LastSky.z / (1.25 * perTexel));
    // The nearest distance as the mask keeps it: a texel kept below it is sky (0) or terrain too near.
    float least = log2(1.0 + nearest * 0.5) / 13.0;
    for (int j = -reach; j <= reach; j++) {
        for (int i = -reach; i <= reach; i++) {
            if (texelFetch(LastDepth, at + ivec2(i, j), 0).r < least) return false;
        }
    }
    return true;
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
    // Each texel read once: the top in its first two bytes, the leaves over it in its third.
    vec4 x00 = floor(texelFetch(SurfaceMask, c, 0) * 255.0 + 0.5);
    vec4 x10 = floor(texelFetch(SurfaceMask, c + ivec2(1, 0), 0) * 255.0 + 0.5);
    vec4 x01 = floor(texelFetch(SurfaceMask, c + ivec2(0, 1), 0) * 255.0 + 0.5);
    vec4 x11 = floor(texelFetch(SurfaceMask, c + ivec2(1, 1), 0) * 255.0 + 0.5);
    vec4 tops = vec4(x00.r, x10.r, x01.r, x11.r) + 256.0 * vec4(x00.g, x10.g, x01.g, x11.g);
    if (min(min(tops.x, tops.y), min(tops.z, tops.w)) < 1.0) return 1.0;
    tops -= vec4(x00.b, x10.b, x01.b, x11.b);
    float top = mix(mix(tops.x, tops.y, f.x), mix(tops.z, tops.w, f.x), f.y);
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
    if (Pass != 4 && old(64) && Shape.w > 0.05 && sunDir.y > 0.05) {
        vec2 under = at.xz + sunDir.xz * ((NEUTRAL - at.y) / sunDir.y) - Drift * 0.55;
        shade = 0.3 * (1.0 - smoothstep(Shape.w * 0.8, Shape.w, umbrellaRho(under, 1.0))) * smoothstep(0.0, 0.6, Shape.w)
                * (1.0 - nightness) * fade;
        // The light map darkens the same ground under the ash already: only the shadow's outline is laid on it then.
        shade *= 1.0 - 0.65 * clamp(AshDark, 0.0, 1.0);
    } else if (Pass != 4 && !old(64) && sunDir.y > 0.05) {
        // How much of the sun the cloud keeps off this ground: the umbrella's share, along the sun's way through its
        // level, and the column's, one test of its shape two units up the sun's way. Laid on in full (up to 0.55):
        // with the light map's darkening counted against it, the ash plain under a near-black sky stayed lit as at
        // noon, four and a half times as bright as the sky over it.
        float cover = 0.0;
        if (Shape.w > 0.05) {
            vec2 under = at.xz + sunDir.xz * ((NEUTRAL - at.y) / sunDir.y) - Drift * 0.55;
            cover = (1.0 - smoothstep(Shape.w * 0.8, Shape.w, umbrellaRho(under, 1.0))) * smoothstep(0.0, 0.6, Shape.w);
        }
        float columnSize;
        float column = columnShape(at + sunDir * 2.0, columnSize);
        cover = min(1.0, cover + 0.6 * smoothstep(-0.05, 0.1, column));
        shade = 0.35 * cover * (1.0 - 0.4 * clamp(AshDark, 0.0, 1.0)) * (1.0 - nightness) * fade;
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

// How far the haze has taken the land at this distance across from the eye (units): all of it past the last land drawn.
float landFog(float across) {
    if (LandFogEnd.z <= 0.0) return 0.0;
    float x = max(across - LandFog.x, 0.0) / max(LandFog.y, 1.0e-4);
    float bend = x * LandFogEnd.x;
    float share = clamp(x, 0.0, 1.0);
    if (LandFogEnd.y > 1.5) share = 1.0 - exp(-bend * bend);
    else if (LandFogEnd.y > 0.5) share = 1.0 - exp(-bend);
    return max(mix(LandFog.z, LandFog.w, share), smoothstep(0.85, 1.0, across / LandFogEnd.z));
}

// The air before an eruption kilometres off (PuffHaze.far, the bombs' trails take it alike): the share of the haze's colour
// that ash so high over the vent takes, near to what the land at that distance has of it. Nothing is changed within some
// three kilometres. The column stood there in full colour over a mountain all but gone in the far fog. Less the higher it
// stands, and never all of it. With no land drawn that far a clear day's air is taken. A shader pack has its own (findAir).
float farAir(float across, float up) {
    float blocks = across * UnitBlocks;
    float far = smoothstep(2800.0, 3900.0, blocks);
    if (far <= 0.0 || WaveBoost > 0.5) return 0.0;
    float land = FarTerrain > 0.5 && LandFogEnd.z > 0.0 ? landFog(across) : 1.0 - exp(-blocks / 3500.0);
    return far * min(land, 0.75) * mix(1.0, 0.2, smoothstep(0.0, 2000.0, up * UnitBlocks));
}

// Where on the screen the way to off lies (from the eye), kept on it.
vec2 screenAt(vec3 off) {
    vec3 view = off * mat3(ViewToWorld);
    return clamp(view.xy / (RayScale * max(-view.z, 1.0e-4)) * 0.5 + 0.5, vec2(0.01), vec2(0.99));
}

// The same under a shader pack, which fogs the land in its own way and tells nobody how: read off its picture. How near
// the land's colour there, so far across the way h and at that height, has come to the sky's over it, against how far
// from the sky's the near land's is. The least of three places side by side, so that one pale thing standing on clear
// land (snow, a building) takes no strip out of the cloud over it.
//
// All of it goes by the picture's own brightness. At night and in the dark under the ash, land and sky are both near
// black and differ by a few hundredths: against a fixed measure any land passed there for fogged land, and the ash low
// over it was gone. And where even the near land is as good as the sky's colour in such a dark picture, nothing can be
// told of the far land, and nothing is taken off the ash.
float packLandFog(vec2 h, float across, float ground) {
    float slope = (ground - Eye.y) / max(across, 1.0e-4);
    vec3 sky = textureLod(NearDepth, screenAt(vec3(h.x, max(slope, 0.0) + 0.06, h.y)), 3.0).rgb;
    vec2 at = screenAt(vec3(h.x, slope - 0.01, h.y));
    vec3 near = textureLod(NearDepth, screenAt(vec3(h.x, min(5.0 * slope, slope - 0.15), h.y)), 3.0).rgb;
    float gap = 0.0;
    for (int side = -1; side <= 1; side++) {
        vec3 land = textureLod(NearDepth, clamp(at + vec2(0.03 * float(side), 0.0), vec2(0.01), vec2(0.99)), 1.5).rgb;
        gap = max(gap, length(land - sky));
    }
    float apart = length(near - sky);
    float bright = max(length(near), length(sky));
    float share = 1.0 - clamp(gap / max(apart, max(min(0.25, 0.7 * bright), 1.0e-4)), 0.0, 1.0);
    float told = max(smoothstep(0.1, 0.3, apart / max(bright, 1.0e-4)) * smoothstep(0.01, 0.03, apart),
            smoothstep(0.5, 1.0, bright));
    // Clear far land comes to some four tenths by its own paleness, land gone in a pack's fog to over seven.
    return told * smoothstep(0.45, 0.75, share);
}

bool airKnown = false;   // whether the pack's own air has been worked out (findAir)
float packHaze = -1.0;   // this ray's packLandFog, once one of its samples has asked for it
// The highest the haze's floor may lie. A summit's cloud stands on its mountain, and the haze measured over the ground
// under each sample took the column's own foot out over the current that hides the mountain, a pale gap at its neck:
// once there is a current, the haze lies no higher than the land at the current's end on the viewer's side.
float hazeCap = 1.0e6;

// How much of the ash at p, so high over the ground, is lost in the haze that lies on the land under it. The land some
// way off goes into the fog, or ends where nothing further is drawn, while the ash that stands on it was as clear as
// close by: its foot ended along a hard line over a band of fog, and the cloud hung in the air over the horizon. Its
// foot goes into the same haze now, all of it at the ground where the land is gone, and rises out of it, fast at first,
// over the next eighth of the distance (sixty to eight hundred blocks): the column over that stands clear, as a storm's
// tower does over a misty plain. Land that is only a little hazed takes nothing off its cloud, and nothing is taken off
// ash close by: what stands behind it there is near land, not the haze, and a pale land would pass for a fogged one.
float footHaze(vec3 p, float height) {
    float across = length(p.xz - Eye.xz);
    float rise = clamp(0.125 * across, 60.0 / UnitBlocks, 800.0 / UnitBlocks);
    float away = smoothstep(500.0, 1200.0, across * UnitBlocks);
    if (height >= rise || away <= 0.0) return 0.0;
    float fog = smoothstep(0.3, 1.0, landFog(across));
    if (Pass == 2 && LandFogEnd.x >= 0.0) {
        if (packHaze < 0.0) packHaze = packLandFog((p.xz - Eye.xz) / max(across, 1.0e-4), across, p.y - height);
        // Nearer than two kilometres the air laid before the ash (airBefore) does it: judged ray by ray from the land
        // behind, this drew pale streaks and upright bands across a current so near.
        fog = max(fog, airKnown ? packHaze * smoothstep(1900.0, 2300.0, across * UnitBlocks) : packHaze);
    }
    float under = 1.0 - max(height, 0.0) / rise;
    return away * fog * under * under;
}

// A shader pack's own air before the ash (pass 2, LastSky.x under 0): how far it has taken the land at the vent's distance
// towards the sky's colour, as last frame's picture had it (caldera_blit.fsh, airNow; its texel lies in LastDepth), and
// that sky's colour along this ray, taken no lower than just over the horizon.
float airMost = 0.0;
vec3 airColour = vec3(0.0);

void findAir(vec3 ray) {
    if (Pass != 2 || LastSky.x > -0.5 || LandFogEnd.x < 0.0) return;
    airKnown = true;
    airMost = clamp(texelFetch(LastDepth, ivec2(int(-LastSky.x - 0.5), 0), 0).r, 0.0, 0.98);
    if (airMost < 0.004) airMost = 0.0;
    float across = max(length(ray.xz), 1.0e-3);
    airColour = textureLod(NearDepth, screenAt(vec3(ray.x, max(ray.y, 0.05 * across), ray.z)), 4.0).rgb;
}

// The share of that air before the ash at p: by how far off it is, none of it close by, and thinning upwards, since such
// air lies low. Left out, the land two or three kilometres off went over to the pack's pale haze and the cloud on it
// stayed black and sharp, hung in the air before the picture.
float airBefore(vec3 p) {
    float across = length(p.xz - Eye.xz);
    float share = 1.0 - pow(1.0 - airMost, across / max(length(Eye.xz), 1.0e-4));
    return share * smoothstep(500.0, 1500.0, across * UnitBlocks)
            * mix(0.18, 1.0, exp(-max(p.y, 0.0) * UnitBlocks / 380.0));
}

// How far off Distant Horizons' far terrain stands at uv, units; 1e7 where it drew none (its depth's far end: 1, or 0
// reversed) or its depth is not to be had.
float dhDistance(vec2 uv) {
    if (DhDepthParams.x < 0.5) return 1.0e7;
    float dh = texelFetch(DhDepth, ivec2(uv * vec2(textureSize(DhDepth, 0))), 0).r;
    if (DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999) return 1.0e7;
    return length(pointAtDhDepth(dh));
}

// The terrain furthest off among the screen's pixels under this texel of the ash's picture (ratio pixels to a texel), the
// game's or Distant Horizons', units; 1e7 where all of them are sky.
float edgeDistance(vec2 ratio) {
    vec2 screen = ratio * HalfSize;
    ivec2 lo = ivec2(floor((gl_FragCoord.xy - 0.5) * ratio));
    ivec2 hi = min(ivec2(ceil((gl_FragCoord.xy + 0.5) * ratio)), min(lo + 4, ivec2(screen)));
    float most = -1.0;
    for (int y = lo.y; y < hi.y; y++) {
        for (int x = lo.x; x < hi.x; x++) {
            float depth = texelFetch(SceneDepth, ivec2(x, y), 0).r;
            float at = depth < 0.999999 ? length(pointAtDepth(depth)) : dhDistance((vec2(x, y) + 0.5) / screen);
            if (at < 1.0e6) most = max(most, at);
        }
    }
    return most < 0.0 ? 1.0e7 : most;
}

void main() {
    sunDir = normalize(SunDir);
    ringBounds();
    nightness = LightState.x;
    flowNow = vec3(0.0);
    warpNow = vec3(0.0);
    footprint = 0.0;
    vec3 ray = normalize(worldRay);
    if (Pass == 0 && LastSky.x > 0.5 && coveredLastFrame(ray)) discard;
    // With no depth known (the sky), as far as a caldera's column can be seen: it is drawn from anywhere in the world.
    float far = 400.0;
    // Where the march starts (units): at the eye, but for the ash behind a see-through surface (pass 5) at that surface.
    float near0 = 0.0;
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
    if (Pass == 5) {
        // Behind glass, water or ice: only where the depth after the see-through blocks is nearer than the depth before
        // them, from that surface on to the terrain behind it (or the sky, where nothing else lays the ash there). The
        // ash in front of the surface is the late pass's own (pass 1), laid over it as before.
        vec2 ratio = vec2(textureSize(SceneDepth, 0)) / max(HalfSize, vec2(1.0));
        ivec2 texel = ivec2(gl_FragCoord.xy * ratio);
        float behind = texelFetch(SceneDepth, texel, 0).r;
        float surface = texelFetch(NearDepth, texel, 0).r;
        if (surface >= behind) discard;
        if (behind < 0.999999) {
            far = length(pointAtDepth(behind));
        } else {
            // Sky to the game behind the surface, but Distant Horizons may have drawn its far terrain there, over the
            // sky pass's ash, as pass 1 finds it: the ray then ends on that terrain. Where it shows none either, the
            // sky pass's ash shows through the surface already, unless nothing lays the ash on the sky (SkyBehind):
            // then the ray goes on, known to clear the land, as pass 2's does.
            float dh = DhDepthParams.x > 0.5 ? texelFetch(DhDepth, ivec2(screenUV * vec2(textureSize(DhDepth, 0))), 0).r
                    : 1.0 - DhDepthParams.w;
            bool dhSky = DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999;
            if (!dhSky) far = length(pointAtDhDepth(dh));
            else if (SkyBehind < 0.5) discard;
            else if (DhDepthParams.x > 0.5) skyKnown = true;
        }
        near0 = length(pointAtDepth(surface));
        if (near0 >= far) discard;
        if (far < 59.0 && (UnitBlocks < 999.0 || far > Reach * 0.9)) {
            hitKnown = true;
            hitAt = Eye + ray * far;
        }
    } else if (Pass != 0) {
        // The depth texel under this pixel's middle, found the same way the blit finds it for this texel, so the blit
        // can tell which of the ash's texels saw the same surface as the screen's pixel.
        vec2 ratio = vec2(textureSize(SceneDepth, 0)) / max(HalfSize, vec2(1.0));
        float depth = texelFetch(SceneDepth, ivec2(gl_FragCoord.xy * ratio), 0).r;
        if (depth < 0.999999) {
            far = length(pointAtDepth(depth));
        } else if (Pass == 1) {
            // Sky to the game, but Distant Horizons may have drawn its far terrain there, over the sky pass's ash: the ash
            // in front of that terrain is laid again here, out to it.
            far = dhDistance(screenUV);
            // Sky to both, which the sky pass drew: only where none of the screen's pixels under this texel saw terrain.
            // The land's furthest edge is often a pixel high: no texel's middle fell on it, and it stood through the
            // cloud as a pale dashed line along the horizon the cloud hides.
            if (far > 1.0e6) far = edgeDistance(ratio);
            if (far > 1.0e6) discard;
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
    // Where the ray meets the terrain, when a depth says so (units), and how the ash meets it there. The march stopped
    // hard at the surface, and where the ash met the ground it ended along a line a texel wide. Now it thins over the
    // last few blocks in front of the surface (as a soft particle does): three blocks near, up to twenty-four far off.
    float far0 = far;
    bool depthKnown = Pass != 0 && far < 59.0;
    float soft = clamp(0.015 * far0 * UnitBlocks, 3.0, 24.0) / UnitBlocks;
    bool softContact = depthKnown && !old(2);
    // The game's own fog on that terrain, by its own measure (the larger of the distance across and the height, as
    // the game's fog on its terrain counts it). The far edge of the game's terrain is drawn in the fog's colour, as
    // the sky is, but still writes its depth: the ash behind it, laid on the sky first, was cut away there by the late
    // pass, and every far tree punched a notch of the fog's colour into the cloud. Where that terrain is fogged, the
    // ash behind it is laid over it too, by the fog's share, so the fogged land reads as the sky does. Only where the
    // game's own fog is what lies there: not under Distant Horizons (the game's fog is off) nor a shader pack (its own).
    float fogShare = 0.0;
    // Only the ordinary fog at the edge of the game's terrain: under a fog closing in (water, blindness, a thick-fog
    // biome) the walls a few blocks off are fogged too, and the ash would have been laid over a cave's walls.
    if ((Pass == 1 || Pass == 5) && depthKnown && FarTerrain < 0.5 && CloudFogEnd > 0.5 * Reach * UnitBlocks && !old(4)) {
        vec3 hit = ray * far0 * UnitBlocks;
        fogShare = smoothstep(CloudFogStart, max(CloudFogEnd, CloudFogStart + 1.0), max(length(hit.xz), abs(hit.y)));
    }
    // Laid over only where that terrain is well into its fog, a quarter of the way and more: the notches were the far
    // blocks in their fog's colour, and a block barely fogged shows its own. For a share of a few hundredths the march
    // ran on past the terrain to the box's end, and most of what the late pass's ash cost more came from there.
    float fillShare = smoothstep(0.25, 0.9, fogShare);
    bool fillPast = fillShare > 0.005;
    // Whether the eye is in the ash itself: the clear space round it, and the ash's own colour for its haze. The
    // ring's vents' columns read here at the eye, as before (the client's copy of the shapes has none of them).
    float eyeInside = 0.0;
    if (!old(16)) {
        float ventSize;
        float ventsAtEye = -10.0;
        for (int i = 0; i < VENTS; i++) {
            if (i >= OpenVents) break;
            ventsAtEye = max(ventsAtEye, ventShape(Eye, i, ventSize));
        }
        eyeInside = max(clamp(EyeInside, 0.0, 1.0), smoothstep(-0.02, -0.005, ventsAtEye));
    }

    vec3 lit = vec3(dot(SkyColor, vec3(0.3333))) * 0.75 + SunColor * 0.4;
    for (int k = 0; k < 3; k++) waveLayer(k, ray, far, lit);
    waveA[3] = 0.0;
    waveT[3] = 1.0e9;
    // Behind a see-through surface, only the wave's layers past it: those in front are the late pass's.
    for (int k = 0; k < 3; k++) if (waveT[k] < near0) waveA[k] = 0.0;
    // Kilometres off the wave's rings go fainter as the rest hazes, or they stood out over it (farAir).
    for (int k = 0; k < 3; k++) {
        if (waveA[k] > 0.0) waveA[k] *= 1.0 - 0.8 * farAir(waveT[k] * length(ray.xz), 0.0);
    }

    // The box everything stands in.
    float drift = length(Drift);
    float top = max(max(Shape.x, Shape.w > 0.02 ? NEUTRAL + 0.6 : 0.0), 2.3) + 0.7;
    // The umbrella's own reach: drawn out downwind by the wind's share and lobed (umbrellaRho).
    float windShare = drift > 1.0e-4 && Shape.w > 0.0 ? min(1.0, drift / (0.35 * Shape.w)) : 0.0;
    // Its waves and bays push the rim out by a quarter at most (1.26), and the rim's deep lobes push it out further
    // still, by as far as lobes of the rim's size can reach (umbrellaShape, lobeReach) over the outline's own slope
    // (0.7): left out, the box cut the outermost lobes off along a straight line.
    float rimPush = Shape.w > 0.02 ? lobeReach(rimLobe(Shape.w)) / 0.7 : 0.0;
    // The current's: the ellipse's, or over the land as far as it has come.
    float currentOut = CurrentRun.w > 0.5 ? CurrentDip.w : max(Shape.y, Shape.z);
    if (UnitBlocks < 999.0 && Shape.y > 0.02 && Linger.y > 0.02)
        hazeCap = groundAt(Eye.xz * min(currentOut / max(length(Eye.xz), 1.0e-4), 1.0));
    float reach = max(max((Shape.w + rimPush) * (1.0 + 0.8 * windShare) * 1.26 + drift * 0.55, currentOut),
            RING * 1.15 + 0.5);
    reach = max(reach, (ColumnBase + 0.15 * Shape.x) * 1.5 + drift * 0.5) + 0.1;
    boxReach = reach;
    // Under the vent: the caldera's own allowance; a summit's (a smaller unit) down to the lowest ground groundAt allows.
    // The caldera's, where this ray's depth is known, down to the lowest ground too: its current runs out over land
    // lower than the vent, and a floor forty blocks under the vent cut it off in the far valleys. A ray that knows no
    // depth (the sky pass) keeps the shallow floor, or the current would be drawn under the hills it runs behind.
    float shallow = far < 59.0 ? GroundLow - 0.03 : -0.04;
    float floorY = UnitBlocks > 999.0 ? shallow : GroundLow - 30.0 / UnitBlocks;
    // The game's fog's end, blocks (its render distance until the fog is known): its own terrain ends in that haze.
    float fogEndB = CloudFogEnd > 0.5 ? CloudFogEnd : Reach * UnitBlocks;
    // Past it by half as far again and more, with no land drawn there (no Distant Horizons) and no depth along this
    // ray, the columns stood over the haze band with nothing under them, cut flat. Their foot goes on down under the
    // vent instead, by up to three twentieths of the vent's distance (behind the near hills, which hide it as the land
    // between hides a far column's foot), fading into the haze (below); the current keeps its old floor there.
    float farFrom = 1.5 * fogEndB, farTo = 3.0 * fogEndB;
    if (FarTerrain < 0.5 && far >= 59.0 && !old(8)) {
        footDrop = 0.15 * length(Eye.xz) * smoothstep(farFrom, farTo, length(Eye.xz) * UnitBlocks);
        if (footDrop > 0.0) {
            surgeFloor = floorY;
            floorY = min(floorY, -VentDrop - footDrop - 0.01);
        }
    }
    vec3 low = vec3(-reach, min(-0.3, floorY - 0.05), -reach), high = vec3(reach, top, reach);
    vec3 inverse = 1.0 / mix(vec3(0.00001), ray, greaterThan(abs(ray), vec3(0.00001)));
    vec3 a = (low - Eye) * inverse, b = (high - Eye) * inverse;
    vec3 nearSide = min(a, b), farSide = max(a, b);
    float enter = max(near0, max(nearSide.x, max(nearSide.y, nearSide.z)));
    float boxLeave = min(farSide.x, min(farSide.y, farSide.z));
    float leave = fillPast ? boxLeave : min(far, boxLeave);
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
    vec3 colour = vec3(0.0);
    float transmittance = 1.0;
    findAir(ray);
    float hazed = 0.0;   // of the picture, the share where ash stands that the land's haze hides (footHaze)
    float t = enter;
    float outside = enter;   // the last distance found empty, or -1 once inside
    int steps = int(QualitySteps.x + 0.5);
    int halvings = int(QualitySteps.y + 0.5);
    heldLeft = steps / 3;
    int frontLight = int(Quality.y + 0.5);
    // Where no depth says what the ray meets (the sky, or terrain drawn by others past the game's own, under a shader
    // pack), the ground known coarsely stops it: past a far village, under the hills, nothing of the current behind them
    // is laid over them. Never the sky pass's: the terrain, Distant Horizons' too, is drawn over its ash afterwards and
    // hides what lies behind it to the pixel, while the coarse ground, which stands over the real one round a summit,
    // cut the current off along its own skyline and left a strip of clear sky over the mountain's.
    // Only where something draws terrain past the game's own (Distant Horizons): without it nothing stands there but the
    // game's fog and the sky, and a current cut along hills no one sees hung in the air, its foot missing.
    bool blind = Pass != 0 && far >= 59.0 && !skyKnown && FarTerrain > 0.5;
    overGround = Pass == 0 || skyKnown || far < 59.0;
    // Where the ray ends on terrain the ground is that terrain's for its last stretch (shapeAt), whatever the coarse
    // ground says further back. A stride worked out from the coarse ground, a hundred blocks under a cone's flank,
    // carried the march clean past that stretch: the current was never found lying on the far flank it ran down, and
    // the flank stood bare until the game's own chunks came into view. The march now always lands a sample in it.
    float lastStretch = hitKnown ? min(leave, far0) - 45.0 / UnitBlocks : 1.0e9;
    for (int i = 0; i < steps && t < leave; i++) {
        // Past fogged terrain only the fog's share of the ash there shows: done once that share of the light left
        // would not be seen.
        if (fillPast && t > far0 && transmittance * fillShare < 0.04) break;
        // Fine close by, where a slice of a dense cloud would show as a flat sheet; coarser far off.
        float stride = clamp(0.002 + t * 0.0055, 0.004, 0.07) * mix(1.6, 1.0, Detail) * Quality.x;
        // From inside the ash the march went on through the clear space round the eye (its first eighty blocks) and
        // on past it with the light little dimmed yet, every sample with its small lobes and three steps to the sun:
        // a millisecond more a frame. In there the lobes' fine shapes are not seen: from inside, each step half as
        // long again, no sample reads the small lobes or takes more than one long step to the sun, and the march is
        // done a little sooner (below).
        // Wherever the clear space is, however little (the eye a few blocks out from the ash's surface too).
        bool inAsh = eyeInside > 0.02;
        if (inAsh) stride *= 1.5;
        // Past the terrain, over its fog, twice as long: only a faded share of that ash is laid.
        if (t > far0) stride *= 2.0;
        // The last step stops at what the ray meets: a sample past a wall a few blocks off (a cave's, a room's) drew
        // the ash outside on the wall, over everything above the horizon.
        float seg = min(stride, leave - t);
        // The shape is asked for once a step, where its sample lies, whether or not there is ash there: asked for at
        // the step's start and again at the sample, half the march's work told the same thing twice.
        float at = t + seg * jitter;
        vec3 p = Eye + ray * at;
        float e, lowWeight, groundY, size;
        float sd = shapeAt(p, e, lowWeight, groundY, size);
        // Only past the game's own terrain: nearer, a sky pixel is itself proof the ray clears the ground.
        if (blind && t > Reach * 0.9 && p.y < 800.0 / UnitBlocks
                && p.y < groundY - (6.0 + t * UnitBlocks * 0.008) / UnitBlocks) break;
        // Empty air: stride on by about the distance to the nearest lobe.
        float reachOut = lobeReach(size);
        if (sd < -reachOut - 0.02) {
            float on = t + strideOver(max((-sd - reachOut) * 0.7, 0.008), 0.02 + 0.01 * t);
            if (held) steps++;
            t = t < lastStretch && on > lastStretch ? lastStretch : on;
            outside = t;
            continue;
        }
        // In the ring's later columns (shapeFill) the steps longer by three fifths: they stand behind and between the
        // first four's and the main column, their lobes as big, and cost the most at the ring's climax (round 341).
        if (shapeFill > 0.5) {
            stride *= 1.6;
            seg = min(stride, leave - t);
        }
        // Nothing under the ground: in a cave the rays reach no ash through the rock, and under a pack, whose depth
        // need not be the terrain's, the ground current does not spread over the hills it runs behind. Not asked well
        // over the ground.
        if (p.y - groundY < 100.0 / UnitBlocks && skyOpenUnderLeaves(p) < 0.5) {
            outside = at;
            t += stride;
            continue;
        }
        // One of the ring's later columns (shapeFill): its samples cheaper, with no smallest lobes and one step to the
        // sun; it stands among the first four's and the main column's, which keep theirs.
        bool cheap = shapeFill > 0.5;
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
        int quality = at < Quality.z && transmittance > 0.35 && !inAsh && !cheap ? 2 : 1;
        flowNow = flowAt(p, lowWeight);
        warpNow = warpAt(p);
        // The angle a pixel of the ash's picture spans, about, times the distance.
        footprint = at * 2.0 * RayScale.y / max(HalfSize.y, 1.0);
        float d = density(p, sd, size, e, lowWeight, groundY, quality, fire, shell);
        if (d <= 0.0) {
            // In the lobes' reach but outside them: on by about the distance to their surface.
            outside = at;
            float ahead = -shell > 3.0 * stride ? strideOver(-shell * 0.6, max(stride, 0.02 + 0.01 * t)) : stride;
            if (-shell > 3.0 * stride && held) steps++;
            float on = t + ahead;
            t = t < lastStretch && on > lastStretch ? lastStretch : on;
            continue;
        }
        if (outside >= 0.0) {
            // Just in from outside: the surface lies between the last empty sample and this one. Found by halving, so
            // an opaque cloud's edge is where it is and not where a step happened to land (which drew it in rings).
            float lo = outside, hi = at;
            // No halving to the surface of the ring's later columns: a step's worth off there is not seen behind
            // the first four's, and the halvings cost a march sample each.
            int halve = cheap ? 0 : halvings;
            brief = true;
            for (int b = 0; b < halve; b++) {
                float mid = 0.5 * (lo + hi);
                vec3 q = Eye + ray * mid;
                float e2, w2, g2, s2, f2, sh2;
                float sd2 = shapeAt(q, e2, w2, g2, s2);
                if (density(q, sd2, s2, e2, w2, g2, quality, f2, sh2) > 0.0) hi = mid;
                else lo = mid;
            }
            brief = false;
            at = hi;
            p = Eye + ray * at;
            sd = shapeAt(p, e, lowWeight, groundY, size);
            cheap = shapeFill > 0.5;
            d = max(density(p, sd, size, e, lowWeight, groundY, quality, fire, shell), 0.02);
            outside = -1.0;
            // The steps on in from the surface just found, not from where this pixel's steps happened to fall: each
            // pixel then reads its colour the same depth under the surface as its neighbours, where before the
            // second sample lay anywhere from nothing to two steps in, lit or dark by chance, and drew a stipple of
            // dark dots and contour lines over the near ash.
            t = at - stride * jitter;
        }
        if (d > 0.01) {
            // How much of this sample shows against the terrain the ray meets: thinned over the last few blocks in
            // front of it (the soft contact), and past it, over fogged terrain, by the fog's share (fillPast). In front
            // of fogged terrain the contact is as soft as the terrain is fogged, so nothing changes where the two meet.
            float seenShare = 1.0;
            if (softContact || fillPast) {
                float contact = softContact ? smoothstep(0.0, soft, far0 - at) : 1.0;
                seenShare = at < far0 ? mix(contact, 1.0, fogShare) : fillShare;
            }
            // What this sample's own shape and lobes left behind, read before the light's steps overwrite it.
            float open = lobeOpen;
            float umbrellaShare = shapeUmbrella, ventShare = shapeVent, under = umbrellaUnder;
            // The front samples, the ones the eye sees, step to the sun three times (two inside a lobe's size);
            // the deeper ones, mostly hidden already, fewer. Past two and a half units the lobes are a few pixels
            // across and their creases hardly show: one long step for every sample there (the old three: 512).
            int lightSteps = transmittance > 0.6 ? frontLight : transmittance > 0.3 ? 2 : 1;
            if (at > 2.5 && !old(512)) lightSteps = 1;
            if (inAsh || cheap) lightSteps = 1;
            float depth = sunDepth(p, lightSteps, shell);
            vec2 shaded = underUmbrella(p);
            // The light through the ash keeps its own, softer extinction: thick enough to shade, not to blacken. A
            // crease loses a little of the sun's light too, the share scattered on into it from the lobes round it.
            // The edge between the sunlit side and the shade a little softer than round 310's first pass (32768): a
            // column's lit side seen from inside the current stood as a hard bright beam.
            float edge = old(32768) ? 36.0 : 26.0;
            float sun = 0.85 * (exp(-depth * edge) + 0.32 * exp(-depth * 5.2)) * (1.0 - shaded.x)
                    * mix(1.0, open, 0.2);
            float powder = 1.0 - 0.45 * exp(-d * 3.0);
            // The sky's light greyed and a little warmed (round 310's first pass, 32768: half greyed): its blue on the
            // brown ash came out lilac by day and violet under a shader pack. From inside the ash, all of it greyed.
            vec3 skyGrey = vec3(dot(SkyColor, vec3(0.3333)));
            vec3 sky = old(32768) ? mix(SkyColor, skyGrey, 0.5) : mix(skyGrey * vec3(1.04, 1.0, 0.93), SkyColor, 0.2);
            sky = mix(sky, skyGrey * vec3(1.06, 1.0, 0.9), eyeInside);
            // The sky's light comes from above and all round: less into the creases between lobes, and little onto
            // the umbrella's underside, which looks down on the dark ground and its own ash.
            float skyShare = (0.34 + 0.5 * sat(0.25 + 0.25 * p.y)) * (1.0 - shaded.y)
                    * mix(1.0, open, 0.7) * (1.0 - 0.55 * under * umbrellaShare);
            vec3 ambient = sky * skyShare + vec3(0.045, 0.042, 0.04) * (0.5 + 0.5 * open);
            // Seen from inside, the ash deep under its own surface gets less of the sky's light; never none. Cut to
            // nothing, the ash all round the eye was near black (the land under it lost two minutes on) and the sunlit
            // side of the column over it stood out as a searchlight's beam. The sun's own light on what is seen from
            // in there is dimmed too, as the current's ash round the eye dims it.
            ambient *= mix(1.0, 0.95 + 0.05 * exp(-6.0 * max(shell, 0.0) / max(size, 0.02)), eyeInside);
            sun *= 1.0 - 0.25 * eyeInside;
            vec3 albedo = ashColour(p, lowWeight, ventShare, umbrellaShare, under, groundY);
            // The current's basal underflow, its lowest thirty blocks, is its darkest part.
            if (!old(16)) albedo *= mix(1.0, 0.75 + 0.25 * smoothstep(0.0, 30.0 / UnitBlocks, p.y - groundY),
                    smoothstep(0.4, 0.6, lowWeight));
            // The current's low body, kilometres off: dense ash in its own shade, darker than the sunlit lobes over
            // it. Lit as the column is, its brown came out much as light as the far land round it under the ash fog,
            // and the current could hardly be told from the terrain it ran over. Near the eye, as it was.
            float body = lowWeight * (1.0 - smoothstep(0.02, 0.15, p.y - groundY)) * smoothstep(1.0, 5.0, at);
            albedo *= 1.0 - 0.22 * body;
            // By day the fire a duller orange and mostly near the vents (round 310's first pass, 32768: as at night,
            // everywhere): out in the column's foot it filled the view with a saturated orange-red.
            if (fire > 0.001 && !old(32768)) fire *= mix(0.2 + 0.8 * ventMouth(p.xz), 1.0, nightness);
            vec3 fireTint = old(32768) ? FIRE : mix(vec3(1.3, 0.72, 0.42), FIRE, nightness);
            vec3 burning = fireTint * fire;
            // Lit from below by the fire at the vents: close round them, and by day hardly at all; after dark the glow
            // climbs a little higher up the column.
            burning += vec3(1.0, 0.42, 0.14) * Clock.w * 0.35 * exp(-max(p.y, 0.0) / (0.5 + 0.35 * nightness))
                    * ventNear(p.xz) * (0.25 + 0.75 * nightness) * albedo;
            // After dark the umbrella's underside takes a faint red of the fire and the glowing column under it.
            burning += vec3(1.0, 0.45, 0.2) * Clock.w * 0.08 * nightness * nightness * under * umbrellaShare * albedo;
            vec3 c = albedo * (SunColor * sun * phase * powder + ambient) + burning;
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
            // The haze lies low: a column standing kilometres up over it is seen from far further off than the land.
            hazeRate *= mix(1.0, 0.25, smoothstep(1000.0, 6000.0, (p.y - groundY) * UnitBlocks));
            // From inside, the air between is the ash itself, not the sky's or the fog's colour.
            c = mix(c, mix(haze, albedo * 0.7, eyeInside), max(1.0 - exp(-at * UnitBlocks * hazeRate), gameFog(at)));
            // And kilometres off, the haze the land there stands in; the fire shows through it, after dark all of it.
            float farShare = (1.0 - eyeInside) * farAir(length(p.xz - Eye.xz), p.y + VentDrop);
            if (farShare > 0.0) c = mix(c, haze, farShare) + burning * farShare * mix(0.6, 1.0, nightness);
            if (airMost > 0.0) c = mix(c, airColour, (1.0 - eyeInside) * airBefore(p));
            // Past the game's own terrain, with no land drawn under it (no Distant Horizons), the column's foot and
            // the current's low body fade into the haze band at the horizon, as a far mountain's foot does, instead
            // of ending in a flat cut over it: their lowest tenth of the distance (forty to six hundred blocks) takes
            // the haze's colour and thins, so the band under them shows through. Also for the ash laid over fogged
            // terrain (fillPast), which stands where the game draws no land either.
            // Only the columns, not the current on the ground (on a flank a few hundred blocks off it stood as a pale
            // see-through slab with a straight upright edge), and only past the game's own terrain by half as far
            // again as its fog's end, by the distance across from the eye: the render distance itself was too near.
            // From a quarter of footH over the ground to footH under it, where the foot goes on down (footDrop).
            if (FarTerrain < 0.5 && (far0 >= 59.0 || at > far0) && !old(8)) {
                float footH = clamp(0.10 * at * UnitBlocks, 40.0, 600.0);
                float acrossB = length(p.xz - Eye.xz) * UnitBlocks;
                float footFog = (1.0 - lowWeight) * smoothstep(farFrom, farTo, acrossB)
                        * smoothstep(-0.25 * footH, footH, (groundY - p.y) * UnitBlocks);
                c = mix(c, haze, 0.9 * footFog);
                seenShare *= 1.0 - 0.5 * footFog;
            }
            // Near the eye, inside the ash, a clear space: the nearest blocks show through, little past thirty, nothing
            // past fifty. As thick as anywhere, the eye in the current saw one flat colour; with the space half as
            // deep, the ground under the eye was hardly to be made out.
            float sigmaScale = mix(1.0, mix(0.12, 1.0, smoothstep(12.0, 80.0, at * UnitBlocks)), eyeInside);
            float alpha = (1.0 - exp(-d * SIGMA * sigmaScale * seg)) * seenShare;
            // What the haze on the land hides of it is left out of the picture, not coloured: what is drawn behind
            // there, the fogged land, the sky at the horizon or a shader pack's own, is the haze's true colour.
            float gone = (1.0 - eyeInside) * footHaze(p, p.y - min(groundY, hazeCap));
            colour += c * alpha * transmittance * (1.0 - gone);
            hazed += alpha * transmittance * gone;
            transmittance *= 1.0 - alpha;
            // Done once all but a twenty-fifth of what lies behind is hidden: on ash the rest is not seen (the old
            // fiftieth: 1024). From inside the ash at a tenth: the ash all round is one shade there, and the tenth of
            // the land behind that shows is welcome.
            float least = inAsh ? 0.1 : 0.04;
            if (old(1024)) least = 0.02;
            // And in them the march stops with a tenth of the light left, as from inside the ash.
            if (cheap) least = 0.1;
            if (transmittance < least) break;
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
    float glare = along > near0 && along < far
            ? Clock.z * (0.9 * exp(-off * off * 120.0) + 0.45 * exp(-off * off * 15.0)) : 0.0;
    float white = Clock.z * Clock.z * (1.0 - smoothstep(3.0, 14.0, length(Eye))) * 0.95;
    // The white-out a blink and no more: at most six tenths, gone three tenths of a second after the blast. Along the
    // flash's own tail it washed the whole world to beige paper for a second and more. Kept with the old view from
    // inside the ash (16) too.
    white = min(white, 0.6) * (1.0 - smoothstep(0.15, 0.3, Clock.y));
    // The white-out lies over the whole view once, from the late pass: not again behind the glass.
    if (Pass == 5) white = 0.0;
    // Away from daylight the air round the vent's foot glows with the fire: a red haze over it, wide and low.
    float dark = LightState.x;

    if (along > near0 && along < far + GlowSlack && Clock.w > 0.0) {
        vec3 foot = vec3(0.0, 0.03 - VentDrop, 0.0) - Eye;
        float offFoot = length(cross(normalize(foot + vec3(0.00001)), ray));
        float near = 1.0 / (1.0 + length(foot) * 0.25);
        float core = Clock.w * near * (0.7 * exp(-offFoot * offFoot * 30000.0)
                + 0.12 * dark * exp(-offFoot * offFoot * 2500.0));
        colour += vec3(1.0, 0.72, 0.38) * core * transmittance;
        transmittance *= 1.0 - 0.5 * sat(core);
    }
    float over = sat(max(glare, white));
    float alpha = 1.0 - transmittance - hazed;
    colour = mix(colour, vec3(1.0, 0.95, 0.86), over);
    alpha = mix(alpha, 1.0, over);
    // Into the half-size target, colour already multiplied by opacity.
    fragColor = vec4(colour, alpha) * Opacity;
}
