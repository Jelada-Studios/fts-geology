#version 150

// The bomb puffs, hidden pixel by pixel behind the land. Distant Horizons' far terrain is in none of the game's depth,
// so a puff behind a far hill was drawn over it: where the game drew no terrain of its own (SceneDepth, the level's
// depth as copied) and Distant Horizons' depth (DhDepthParams.x 1; its own, or under a shader pack the one the pack's
// pipeline keeps) has ground nearer than the puff along this pixel's line, the puff fades out over a few blocks behind
// it, so a trail sinking behind a ridge is cut along the ridge's own edge. Under a shader pack (SceneTest 1) the
// level's copied depth is tested here as well, a pixel behind what the level drew thrown away: the depth test of
// whatever target the pack has bound is not relied on alone. A copy that reads nothing at all (cleared) is not
// tested against. With nothing to test, only the faintest are dropped (the game's own shader drops all under a tenth).
//
// The eruption's own ash hides a puff that lies behind it or in it (behind) by as much as the ash's picture covers this
// very pixel: AshLate is the picture as the late pass left it, AshSky as the sky pass did, which holds the ash wherever
// neither the game nor anything else had drawn land (AshOn: whether each is there). A trail is so cut along the
// column's own lobes, as they are drawn.
uniform sampler2D Sampler0;
uniform sampler2D AshLate;
uniform sampler2D AshSky;
uniform vec2 AshOn;
uniform sampler2D SceneDepth;
uniform sampler2D DhDepth;
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform float SceneTest;      // 1: a pixel behind the level's copied depth is thrown away (under a shader pack)
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)
uniform vec4 ColorModulator;
uniform vec2 ScreenSize;

in vec2 texCoord0;
in vec4 vertexColor;
in float ahead;
flat in float behind;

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

// The sprite read smoothly: the mist's sprites are a few pixels across, and a puff near the eye or under
// a shader pack's contrast showed them as a grid of hard squares. Four blended reads, each itself blended between its
// four texels, soften the sprite into a cloud at no cost to its shape. The atlas is read texel by texel (its own
// filtering is nearest), so the blend is done here.
vec4 texel(vec2 at, vec2 size) {
    vec2 p = at * size - 0.5;
    vec2 f = fract(p);
    vec2 b = (floor(p) + 0.5) / size;
    vec2 d = 1.0 / size;
    vec4 a = mix(texture(Sampler0, b), texture(Sampler0, b + vec2(d.x, 0.0)), f.x);
    vec4 c = mix(texture(Sampler0, b + vec2(0.0, d.y)), texture(Sampler0, b + d), f.x);
    return mix(a, c, f.y);
}

vec4 smoothSprite(vec2 at) {
    vec2 size = vec2(textureSize(Sampler0, 0));
    vec2 h = 0.4 / size;
    return 0.25 * (texel(at + vec2(h.x, h.y), size) + texel(at + vec2(-h.x, h.y), size)
            + texel(at + vec2(h.x, -h.y), size) + texel(at + vec2(-h.x, -h.y), size));
}

void main() {
    vec4 colour = smoothSprite(texCoord0) * vertexColor * ColorModulator;
    if (colour.a < 0.004) discard;
    if (SceneTest > 0.5 || DhDepthParams.x > 0.5) {
        float scene = texelFetch(SceneDepth, min(ivec2(gl_FragCoord.xy), textureSize(SceneDepth, 0) - 1), 0).r;
        if (SceneTest > 0.5 && scene > 0.000001 && gl_FragCoord.z > scene) discard;
        if (DhDepthParams.x > 0.5 && scene >= 0.999999) {
            vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
            float dh = texelFetch(DhDepth, ivec2(uv * vec2(textureSize(DhDepth, 0))), 0).r;
            bool sky = DhDepthParams.w > 0.5 ? dh <= 0.000001 : dh >= 0.999999;
            if (!sky) {
                float ground = dhAhead(dh);
                colour.a *= 1.0 - smoothstep(0.0, max(6.0, ground * 0.006), ahead - ground);
                if (colour.a < 0.004) discard;
            }
        }
    }
    if (behind > 0.002 && AshOn.x + AshOn.y > 0.5) {
        vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
        float ash = AshOn.x > 0.5 ? texture(AshLate, uv).a : 0.0;
        if (AshOn.y > 0.5
                && texelFetch(SceneDepth, min(ivec2(gl_FragCoord.xy), textureSize(SceneDepth, 0) - 1), 0).r >= 0.999999) {
            ash = max(ash, texture(AshSky, uv).a);
        }
        colour.a *= 1.0 - behind * clamp(ash, 0.0, 1.0);
        if (colour.a < 0.004) discard;
    }
    fragColor = colour;
}
