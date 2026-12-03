#version 150

#moj_import <fog.glsl>

// The weather's clouds in the mod's own pass under Distant Horizons (CloudStage), as the game's cloud shader draws
// them, but hidden pixel by pixel behind its far terrain. That terrain is in none of the game's depth: where its own
// depth (DhDepth) has ground nearer than the cloud along this pixel's line, the pixel is thrown away, so a far
// mountain standing in front of the deck cuts it along its own edge; the game's own terrain is kept in front by the
// game's depth test as always. And over that far terrain a cloud goes into the fog by growing thin, not by taking the
// fog's colour: the fog's colour is the sky's at the horizon, and the far cells drawn in it stood as pale flat patches
// on the mountains behind them, the field's square rim with them. Over the sky the fog is the game's, as before.
uniform sampler2D Sampler0;
uniform sampler2D DhDepth;

uniform vec4 ColorModulator;
uniform float FogStart;
uniform float FogEnd;
uniform vec4 FogColor;
uniform vec2 ScreenSize;
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)

in vec2 texCoord0;
in float vertexDistance;
in vec4 vertexColor;
in vec4 normal;
in float ahead;

out vec4 fragColor;

// The distance straight ahead of the eye at one of Distant Horizons' depths, worked back through its own projection,
// as the eruption's puffs read it (caldera_puff.fsh).
float dhAhead(float depth) {
    float ndc = depth * 2.0 - 1.0;
    float under = ndc * DhDepthRow.z - DhDepthRow.x;
    if (abs(under) < 1.0e-7) return 1.0e7;
    return max(-(DhDepthRow.y - ndc * DhDepthRow.w) / under, 0.0);
}

void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor * ColorModulator;
    if (color.a < 0.1) {
        discard;
    }
    bool land = false;
    if (DhDepthParams.x > 0.5) {
        vec2 uv = gl_FragCoord.xy / max(ScreenSize, vec2(1.0));
        float dh = texelFetch(DhDepth, min(ivec2(uv * vec2(textureSize(DhDepth, 0))), textureSize(DhDepth, 0) - 1), 0).r;
        land = DhDepthParams.w > 0.5 ? dh > 0.000001 : dh < 0.999999;
        if (land && dhAhead(dh) < ahead) {
            discard;
        }
    }
    if (land) {
        float fade = linear_fog_fade(vertexDistance, FogStart, FogEnd);
        if (fade < 0.004) {
            discard;
        }
        fragColor = vec4(color.rgb, color.a * fade);
    } else {
        fragColor = linear_fog(color, vertexDistance, FogStart, FogEnd, FogColor);
    }
}
