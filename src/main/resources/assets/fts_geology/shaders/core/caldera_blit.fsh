#version 150

// Lays the caldera preview's ash, drawn at half the screen's size with its colour already multiplied by its opacity,
// over the scene.
//
// Over the terrain (DepthAware 1) the four ash texels round each screen pixel are blended as a plain smooth upscale
// would, but each weighed by how near the depth its own ash march stopped at lies to this pixel's own depth: along a
// ridge seen against the sky, or the caldera's rim against the cloud, a pixel on the rim takes the ash of the texels
// that saw the rim, and a pixel of sky the ash of those that saw the sky. A plain upscale blends the two across the
// edge, which drew a pale or dark seam (a halo) along every edge. In the sky pass no depth is known yet: a plain
// upscale. Where the game drew no terrain, Distant Horizons' far terrain is read from its own depth (DhDepthParams.x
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
out vec4 fragColor;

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

void main() {
    ivec2 size = ivec2(HalfSize);
    if (DepthAware == 0 || size.x < 2 || size.y < 2) {
        vec4 c = texture(Cloud, screenUV);
        if (c.a < 0.002) discard;
        fragColor = c;
        return;
    }
    vec2 depthSize = vec2(textureSize(SceneDepth, 0));
    float here = surfaceDistance(screenUV, texelFetch(SceneDepth, ivec2(screenUV * depthSize), 0).r);
    // The ash texels round this pixel, and how far into the square between them it lies.
    vec2 at = screenUV * HalfSize - 0.5;
    vec2 corner = floor(at);
    vec2 f = at - corner;
    // Found the same way the cloud pass found its own depth texel, so each texel's depth is the one its march used.
    vec2 ratio = depthSize / HalfSize;
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    vec4 closest = vec4(0.0);
    float closestGap = 1.0e9;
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
        if (gap < closestGap) {
            closestGap = gap;
            closest = c;
        }
    }
    // When no texel saw this pixel's surface (a thin thing a texel wide), the one that came nearest.
    vec4 c = weights > 1.0e-4 ? sum / weights : closest;
    if (c.a < 0.002) discard;
    fragColor = c;
}
