#version 150

// The sky pass's lever (round 310), made once a frame from the level's depth after its entities: for each texel of
// the ash's picture, whether the terrain covered every pixel of the screen that texel spans, and how near the nearest
// of them stood. The next frame's sky pass leaves out a ray only where all the texels round it say covered
// (caldera_cloud.fsh, coveredLastFrame). Each texel reads all the depth under it, not a few points: a gap against the
// sky narrower than the points' spacing (the holes in a canopy of leaves, between grass blades on a ridge, a fence)
// fell between them, and the ash behind it was never drawn there.
//
// Out: red 0 where any pixel under the texel saw the sky; else the nearest pixel's distance along the view (blocks)
// as log2(1 + z / 2) / 13, rounded down to the byte it is kept in, so that what is read back is never farther than
// the terrain stood.

uniform sampler2D Depth;
uniform mat4 InverseProjection;
uniform vec2 MaskSize;
out vec4 fragColor;

void main() {
    ivec2 size = textureSize(Depth, 0);
    vec2 ratio = vec2(size) / max(MaskSize, vec2(1.0));
    ivec2 cell = ivec2(gl_FragCoord.xy);
    ivec2 lo = clamp(ivec2(floor(vec2(cell) * ratio)), ivec2(0), size - 1);
    ivec2 hi = clamp(ivec2(ceil(vec2(cell + 1) * ratio)), lo + 1, size);
    float nearest = 1.0;
    for (int y = lo.y; y < hi.y; y++) {
        for (int x = lo.x; x < hi.x; x++) {
            float depth = texelFetch(Depth, ivec2(x, y), 0).r;
            if (depth >= 0.999999) {
                fragColor = vec4(0.0, 0.0, 0.0, 1.0);
                return;
            }
            nearest = min(nearest, depth);
        }
    }
    // Along the view, not the slant distance: never more than it, so the nearness test errs towards marching.
    vec4 view = InverseProjection * vec4(0.0, 0.0, nearest * 2.0 - 1.0, 1.0);
    float z = abs(view.z / view.w);
    float kept = clamp(log2(1.0 + z * 0.5) / 13.0, 0.0, 1.0);
    fragColor = vec4(floor(kept * 255.0) / 255.0, 0.0, 0.0, 1.0);
}
