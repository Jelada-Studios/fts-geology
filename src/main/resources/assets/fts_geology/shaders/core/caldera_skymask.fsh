#version 150

// The sky pass's lever (round 310), made once a frame from the level's depth after its entities: for each texel of
// the ash's picture, whether the terrain covered every pixel of the screen that texel spans, and how near the nearest
// of them stood. The next frame's sky pass leaves out a ray only where all the texels round it say covered
// (caldera_cloud.fsh, coveredLastFrame). Each texel reads all the depth under it, not a few points: a gap against the
// sky narrower than the points' spacing (the holes in a canopy of leaves, between grass blades on a ridge, a fence)
// fell between them, and the ash behind it was never drawn there.
//
// Where the game drew no terrain, Distant Horizons' far terrain counts as well, by its own depth: it is drawn over the sky
// pass's ash too, and the ash in front of it is the late pass's. Without it the sky pass marched all of the ash behind
// the far land, for nothing.
//
// Out: red 0 where any pixel under the texel saw the sky; else the nearest pixel's distance along the view (blocks)
// as log2(1 + z / 2) / 13, rounded down to the byte it is kept in, so that what is read back is never farther than
// the terrain stood.

uniform sampler2D Depth;
uniform mat4 InverseProjection;
uniform vec2 MaskSize;
uniform sampler2D DhDepth;     // Distant Horizons' far terrain's depth, when DhDepthParams.x is 1
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)
out vec4 fragColor;

// The distance straight ahead of the eye at one of Distant Horizons' depths (caldera_cloud.fsh, dhAhead).
float dhAhead(float depth) {
    float ndc = depth * 2.0 - 1.0;
    float under = ndc * DhDepthRow.z - DhDepthRow.x;
    if (abs(under) < 1.0e-7) return 1.0e7;
    return max(-(DhDepthRow.y - ndc * DhDepthRow.w) / under, 0.0);
}

void main() {
    ivec2 size = textureSize(Depth, 0);
    vec2 ratio = vec2(size) / max(MaskSize, vec2(1.0));
    ivec2 cell = ivec2(gl_FragCoord.xy);
    ivec2 lo = clamp(ivec2(floor(vec2(cell) * ratio)), ivec2(0), size - 1);
    ivec2 hi = clamp(ivec2(ceil(vec2(cell + 1) * ratio)), lo + 1, size);
    float nearest = 1.0;
    float ahead = 1.0e7;
    ivec2 dhSize = textureSize(DhDepth, 0);
    for (int y = lo.y; y < hi.y; y++) {
        for (int x = lo.x; x < hi.x; x++) {
            float depth = texelFetch(Depth, ivec2(x, y), 0).r;
            if (depth >= 0.999999) {
                bool seen = false;
                if (DhDepthParams.x > 0.5) {
                    float dh = texelFetch(DhDepth, ivec2((vec2(x, y) + 0.5) / vec2(size) * vec2(dhSize)), 0).r;
                    seen = DhDepthParams.w > 0.5 ? dh > 0.000001 : dh < 0.999999;
                    if (seen) ahead = min(ahead, dhAhead(dh));
                }
                if (!seen) {
                    fragColor = vec4(0.0, 0.0, 0.0, 1.0);
                    return;
                }
                continue;
            }
            nearest = min(nearest, depth);
        }
    }
    // Along the view, not the slant distance: never more than it, so the nearness test errs towards marching.
    vec4 view = InverseProjection * vec4(0.0, 0.0, nearest * 2.0 - 1.0, 1.0);
    float z = min(abs(view.z / view.w), ahead);
    float kept = clamp(log2(1.0 + z * 0.5) / 13.0, 0.0, 1.0);
    fragColor = vec4(floor(kept * 255.0) / 255.0, 0.0, 0.0, 1.0);
}
