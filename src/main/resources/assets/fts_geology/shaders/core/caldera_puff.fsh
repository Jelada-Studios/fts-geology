#version 150

// The bomb puffs, hidden behind Distant Horizons' far terrain: that terrain is in none of the game's depth, so a puff
// behind a far hill was drawn over it. Where the game drew no terrain of its own (SceneDepth, as caldera_blit reads it)
// and Distant Horizons' depth (DhDepthParams.x 1) has ground nearer than the puff along this pixel's line, the puff
// fades out over a few blocks behind it, so a trail sinking behind a ridge is cut along the ridge's own edge. Where
// the game drew its terrain its own depth test does it: Distant Horizons' coarse ground under the loaded chunks is
// not read. With nothing to test, only the faintest are dropped (the game's own shader drops all under a tenth).
uniform sampler2D Sampler0;
uniform sampler2D SceneDepth;
uniform sampler2D DhDepth;
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform vec4 ColorModulator;
uniform vec2 ScreenSize;

in vec2 texCoord0;
in vec4 vertexColor;
in float ahead;

out vec4 fragColor;

void main() {
    vec4 colour = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (colour.a < 0.004) discard;
    vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
    if (DhDepthParams.x > 0.5 && texelFetch(SceneDepth, ivec2(uv * vec2(textureSize(SceneDepth, 0))), 0).r >= 0.999999) {
        float dh = texelFetch(DhDepth, ivec2(uv * vec2(textureSize(DhDepth, 0))), 0).r;
        bool sky = DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999;
        if (!sky) {
            float n = DhDepthParams.y, f = DhDepthParams.z;
            float ground = DhDepthParams.w > 0.5 ? n * f / (n + dh * (f - n)) : n * f / (f - dh * (f - n));
            colour.a *= 1.0 - smoothstep(0.0, max(6.0, ground * 0.006), ahead - ground);
            if (colour.a < 0.004) discard;
        }
    }
    fragColor = colour;
}
