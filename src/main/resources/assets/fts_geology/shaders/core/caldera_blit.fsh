#version 150

// Lays the caldera preview's ash, drawn at half the screen's size with its colour already multiplied by its opacity,
// over the scene.
//
// Over the terrain (DepthAware 1) the four ash texels round each screen pixel are blended as a plain smooth upscale
// would, but each weighed by how near the depth its own ash march stopped at lies to this pixel's own depth: along a
// ridge seen against the sky, or the caldera's rim against the cloud, a pixel on the rim takes the ash of the texels
// that saw the rim, and a pixel of sky the ash of those that saw the sky. A plain upscale blends the two across the
// edge, which drew a pale or dark seam (a halo) along every edge. In the sky pass no depth is known yet: a smooth
// upscale, the sharp kind (Sharp 1, a Catmull-Rom spline over the four by four texels round the pixel, read in nine
// filtered taps) since the picture went from half the screen to two fifths at MEDIUM (round 310), so the lobes' edges
// against the sky keep the crispness the plain one gave at the larger size. Where the game drew no terrain, Distant
// Horizons' far terrain is read from its own depth (DhDepthParams.x
// 1): the late pass lays the ash over that terrain too, and with the game's depth alone every far ridge's edge was
// blended with the sky beside it, a pale line along it where the terrain showed through the ash.
in vec2 screenUV;
uniform sampler2D Cloud;
uniform sampler2D SceneDepth;
uniform sampler2D DhDepth;
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)
uniform mat4 InverseProjection;
uniform vec2 HalfSize;
uniform int DepthAware;
uniform int Sharp;
// Under a shader pack (x 1) the ash is laid on the pack's finished picture, and SceneKey is that picture as it was
// before the ash, a quarter of the screen across with its smaller levels (ClientCalderaPreview.keepSceneKey). y: how
// far the pack's own look is followed (0 to 1); z: the luminance the game's own sky would have behind the cloud, to
// set the pack's against; w: how far the eye is inside the ash (none of the fitting there: the ash all round is what
// is seen, and its thin near part took the pack's pale fog colour, the current gone lavender and see-through).
uniform sampler2D SceneKey;
uniform vec4 PackFit;
// This draw does not lay the ash but works out one texel: how far a shader pack's own air has taken the land at the
// cloud's distance towards the sky's colour, 0 to 1 (measureAir; Measure.x 1 or 2, else 0). It moves by the share
// Measure.y towards what this frame says, or all the way (2), and the cloud's march lays as much of that air before the
// ash (caldera_cloud.fsh, airBefore). FootAt: the vent from the eye in the view's own axes, blocks, and how far off it
// is across the land; UpAt: the way up in the same axes; RayScale: half the view's size at a distance of one.
uniform vec2 Measure;
uniform vec4 FootAt;
uniform vec3 UpAt;
uniform vec2 RayScale;
out vec4 fragColor;

// The picture at uv smoothed up by a Catmull-Rom spline: sixteen texels' worth from nine reads, the middle two of each
// row and column read together by the texture's own filtering (their weights are both positive). The spline overshoots
// a little at a hard edge, so the colour is kept from going under nothing and the cover from going past whole.
vec4 catmullRom(vec2 uv, vec2 size) {
    vec2 at = uv * size;
    vec2 middle1 = floor(at - 0.5) + 0.5;
    vec2 f = at - middle1;
    vec2 w0 = f * (-0.5 + f * (1.0 - 0.5 * f));
    vec2 w1 = 1.0 + f * f * (-2.5 + 1.5 * f);
    vec2 w2 = f * (0.5 + f * (2.0 - 1.5 * f));
    vec2 w3 = f * f * (-0.5 + 0.5 * f);
    vec2 w12 = w1 + w2;
    vec2 t0 = (middle1 - 1.0) / size;
    vec2 t12 = (middle1 + w2 / w12) / size;
    vec2 t3 = (middle1 + 2.0) / size;
    vec4 c = texture(Cloud, vec2(t0.x, t0.y)) * w0.x * w0.y
            + texture(Cloud, vec2(t12.x, t0.y)) * w12.x * w0.y
            + texture(Cloud, vec2(t3.x, t0.y)) * w3.x * w0.y
            + texture(Cloud, vec2(t0.x, t12.y)) * w0.x * w12.y
            + texture(Cloud, vec2(t12.x, t12.y)) * w12.x * w12.y
            + texture(Cloud, vec2(t3.x, t12.y)) * w3.x * w12.y
            + texture(Cloud, vec2(t0.x, t3.y)) * w0.x * w3.y
            + texture(Cloud, vec2(t12.x, t3.y)) * w12.x * w3.y
            + texture(Cloud, vec2(t3.x, t3.y)) * w3.x * w3.y;
    return vec4(max(c.rgb, vec3(0.0)), clamp(c.a, 0.0, 1.0));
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

// Distance from the eye along the view, from a depth texel; the sky far off.
float viewDistance(vec2 uv, float depth) {
    if (depth >= 0.999999) return 1.0e7;
    vec4 view = InverseProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return length(view.xyz / view.w);
}

// The same for the surface seen at uv: the game's terrain, else Distant Horizons' (as the cloud pass reads it), else sky.
float surfaceDistance(vec2 uv, float depth) {
    if (depth < 0.999999 || DhDepthParams.x < 0.5) return viewDistance(uv, depth);
    float dh = texelFetch(DhDepth, ivec2(uv * vec2(textureSize(DhDepth, 0))), 0).r;
    if (DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999) return 1.0e7;
    float ahead = dhAhead(dh);
    vec4 view = InverseProjection * vec4(uv * 2.0 - 1.0, 1.0, 1.0);
    vec3 way = view.xyz / view.w;
    return length(way) * ahead / max(-way.z, 1e-4);
}

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

// Where on the screen a way from the eye lies (the view's own axes); outside 0 to 1 where it is not on it.
vec2 screenOf(vec3 way) {
    if (way.z > -1.0e-3) return vec2(-1.0);
    return way.xy / (RayScale * -way.z) * 0.5 + 0.5;
}

// How far the pack's air has taken the land at the cloud's distance towards the colour of the sky over it, and whether
// anything could be told (x, y). By the darkest there is on that land: a wood, a shaded face or a water is near black
// close by, and seen through air it can be no darker than the air before it. Pale land alone would pass for hazed.
vec2 airNow() {
    float across = max(FootAt.w, 1.0);
    vec3 up = UpAt;
    float rise = dot(FootAt.xyz, up);
    vec3 level = FootAt.xyz - up * rise;
    vec3 side = cross(level, up);
    vec3 sky = vec3(0.0);
    float skies = 0.0;
    for (int i = -3; i <= 3; i++) {
        for (int k = 0; k < 4; k++) {
            vec2 uv = screenOf(level + side * (0.2 * float(i)) + up * across * (0.02 + 0.04 * float(k)));
            if (min(uv.x, uv.y) < 0.01 || max(uv.x, uv.y) > 0.99) continue;
            if (surfaceDistance(uv, textureLod(SceneDepth, uv, 0.0).r) < 1.0e6) continue;
            sky += textureLod(SceneKey, uv, 2.0).rgb;
            skies += 1.0;
        }
    }
    if (skies < 0.5) return vec2(0.0);
    sky /= skies;
    float sum = 0.0;
    float weights = 0.0;
    float seen = 0.0;
    for (int i = -7; i <= 7; i++) {
        for (int k = 0; k < 9; k++) {
            float under = rise - 500.0 * float(k) / 8.0;
            vec2 uv = screenOf(level + side * (0.08 * float(i)) + up * under);
            if (min(uv.x, uv.y) < 0.01 || max(uv.x, uv.y) > 0.99) continue;
            float off = surfaceDistance(uv, textureLod(SceneDepth, uv, 0.0).r) / across;
            float near = smoothstep(0.65, 0.85, off) * (1.0 - smoothstep(1.3, 1.6, off));
            if (near <= 0.0) continue;
            vec3 c = textureLod(SceneKey, uv, 1.0).rgb / max(sky, vec3(0.02));
            float dark = clamp(min(c.r, min(c.g, c.b)), 0.0, 1.0);
            float w = near * exp(-14.0 * dark);
            sum += dark * w;
            weights += w;
            seen += near;
        }
    }
    if (seen < 2.0) return vec2(0.0);
    // Land in clear air comes to some four tenths of the sky's colour by its own light.
    float air = clamp((sum / weights - 0.45) / 0.55, 0.0, 1.0);
    // At night land, ash and sky are all near black, and nothing is told by it.
    air *= smoothstep(0.12, 0.45, dot(sky, LUMA));
    return vec2(air, 1.0);
}

// The ash fitted to a shader pack's picture: the cloud is lit for the game's own sky, but laid after the pack has lit,
// fogged, tone-mapped and graded everything else, so it stood on the picture as if pasted there. Its colour (after
// the opacity is taken back out) follows the brightness and the tint of what the pack drew round it, is kept in the
// range a finished picture has (no light above the pack's own, a little under it, a little less saturated), takes a
// share of the pack's air in front of it, and its thin edges go over to the colour behind them.
vec4 packFit(vec4 c) {
    if (PackFit.x < 0.5 || c.a < 0.002) return c;
    vec3 col = c.rgb / c.a;
    // What the pack drew round this pixel, near (a sixteenth of the screen) and widely (a sixty-fourth).
    vec3 near = textureLod(SceneKey, screenUV, 2.0).rgb;
    vec3 wide = textureLod(SceneKey, screenUV, 4.0).rgb;
    float wideLum = dot(wide, LUMA);
    float follow = PackFit.y * (1.0 - clamp(PackFit.w, 0.0, 1.0));
    // Brightness: the pack's surroundings against the game's own sky, half of it (a square root), darker only. A pack
    // draws its own sky bright through the ash, and brightened after it the ash over the land went pale.
    float exposure = clamp(sqrt(max(wideLum, 0.002) / max(PackFit.z, 0.02)), 0.75, 1.0);
    // Tint: a little of the pack's colour cast over the air round it (more turned the fire-lit current grey-blue).
    vec3 tint = clamp(wide / max(wideLum, 0.02), vec3(0.6), vec3(1.5));
    col *= mix(vec3(1.0), exposure * mix(vec3(1.0), tint, 0.12), follow);
    // The finished picture's range: a little under, a soft shoulder for the bright, a little less saturated.
    col *= 1.0 - 0.08 * follow;
    col = col / (1.0 + 0.6 * follow * max(col - 0.7, 0.0));
    float l = dot(col, LUMA);
    col = mix(col, vec3(l), 0.12 * follow);
    // The pack's air in front of the cloud, and its thin edges going over to what is behind them.
    col = mix(col, wide, 0.04 * follow);
    // Only the fringes: a whole thin layer of ash over the land taken to the pack's pale fog went lavender.
    float thin = 1.0 - smoothstep(0.03, 0.3, c.a);
    col = mix(col, near, 0.3 * thin * follow);
    return vec4(max(col, vec3(0.0)) * c.a, c.a);
}

void main() {
    if (Measure.x > 0.5) {
        vec2 air = airNow();
        float move = Measure.x > 1.5 ? 1.0 : Measure.y * air.y;
        fragColor = vec4(air.x * move, 0.0, 0.0, move);
        return;
    }
    ivec2 size = ivec2(HalfSize);
    if (DepthAware == 0 || size.x < 2 || size.y < 2) {
        vec4 c = Sharp == 1 && size.x >= 4 && size.y >= 4 ? catmullRom(screenUV, HalfSize) : texture(Cloud, screenUV);
        if (c.a < 0.002) discard;
        fragColor = packFit(c);
        return;
    }
    vec2 depthSize = vec2(textureSize(SceneDepth, 0));
    float here = surfaceDistance(screenUV, texelFetch(SceneDepth, ivec2(screenUV * depthSize), 0).r);
    // The sky's ash is the sky pass's: here the texel over the land's last edge has ash too, and laid on the sky beside
    // that edge it counted twice, a dark line along it.
    if (here > 1.0e6) discard;
    // The ash texels round this pixel, and how far into the square between them it lies.
    vec2 at = screenUV * HalfSize - 0.5;
    vec2 corner = floor(at);
    vec2 f = at - corner;
    // Found the same way the cloud pass found its own depth texel, so each texel's depth is the one its march used.
    vec2 ratio = depthSize / HalfSize;
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    vec4 most = vec4(0.0);
    for (int k = 0; k < 4; k++) {
        ivec2 o = ivec2(k & 1, k >> 1);
        ivec2 texel = clamp(ivec2(corner) + o, ivec2(0), size - 1);
        vec2 middle = vec2(texel) + 0.5;
        float there = surfaceDistance(middle / HalfSize, texelFetch(SceneDepth, ivec2(middle * ratio), 0).r);
        float gap = abs(there - here) / max(min(there, here), 0.05);
        vec4 c = texelFetch(Cloud, texel, 0);
        // Each conditional named first, not held in parentheses (see caldera_cloud.fsh's head).
        float plainX = o.x == 1 ? f.x : 1.0 - f.x;
        float plainY = o.y == 1 ? f.y : 1.0 - f.y;
        float plain = plainX * plainY;
        // A gap of a few hundredths (a slope seen at a slant) costs little; a gap of a tenth or more, a surface
        // somewhere else, nearly all. Each texel keeps a small floor of weight, so one that saw this pixel's surface
        // wins over one that did not even when the pixel lies right on the other.
        float w = (plain + 0.02) / (1.0 + gap * gap * 400.0);
        sum += c * w;
        weights += w;
        if (c.a > most.a) most = c;
    }
    // When no texel's middle saw this pixel's surface (a thing a pixel or two wide against the sky, the far land's last
    // edge): the texel that found it under itself all the same (caldera_cloud.fsh, edgeDistance), and so the most ash.
    vec4 c = weights > 1.0e-4 ? sum / weights : most;
    if (c.a < 0.002) discard;
    fragColor = c;
}
