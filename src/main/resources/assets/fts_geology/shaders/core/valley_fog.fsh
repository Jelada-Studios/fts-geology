#version 150

// The morning fog in the valleys (MorningFog), over the finished picture: how much of it lies along this pixel's line up
// to the ground there. The ground is the level's depth, or where the game drew none, Distant Horizons'. The fog's top
// and how thick it is come from a small square of the low ground round the eye (Low), a texel a chunk: its top, half
// blocks over a base height, in red and past 127 blocks in green, its thickness in blue, and in alpha over how many
// blocks it thins out at its top, eighths. Read at a few places along
// the line between the fog's lowest and highest, a pixel's own share of a step apart, so the steps do not show.
uniform sampler2D SceneDepth;
uniform sampler2D DhDepth;
uniform sampler2D Low;

uniform mat4 InverseProjection;
uniform vec4 DhDepthParams;    // on, its near and far planes in blocks, 1 if its depth is reversed (near 1, far 0)
uniform vec4 DhDepthRow;       // its projection's rows for the depth: clip z = x * z + y, clip w = z * z + w (view z)
uniform vec3 Forward;          // straight ahead of the eye
uniform vec3 Eye;              // the eye from the square's corner and base height, blocks
uniform float Span;            // blocks a side of the square
uniform vec2 Slab;             // the lowest and the highest the fog reaches, from the base height
uniform float Thick;           // the share of the light a block of the thickest takes
uniform float Clear;           // blocks round the eye with none (indoors)
uniform float Steps;           // places read along the line, 8 at the most
uniform float Most;            // the most of the picture it may hide
uniform vec3 FogTint;
uniform vec3 SunDir;
uniform vec3 SunTint;

in vec3 worldRay;
in vec2 screenUV;
out vec4 fragColor;


float dhAhead(float depth) {
    float ndc = depth * 2.0 - 1.0;
    float under = ndc * DhDepthRow.z - DhDepthRow.x;
    if (abs(under) < 1.0e-7) return 1.0e7;
    return max(-(DhDepthRow.y - ndc * DhDepthRow.w) / under, 0.0);
}

// How thick it is at a place, 0 to 1: full from some way under its top, thin at it, and not far down under the ground;
// and thinner and thinner away from the eye, long before the land it knows ends, so that no line shows where it does.
float fogAt(vec3 at) {
    vec4 low = texture(Low, at.xz / Span);
    float over = at.y - (low.r + low.g) * 127.5;
    float soft = low.a * 31.875;
    float body = (1.0 - smoothstep(-1.3 * soft, 0.7 * soft, over)) * smoothstep(-60.0, -44.0, over);
    return low.b * body * (1.0 - smoothstep(0.05, 0.50, length(at.xz - Eye.xz) / Span));
}

void main() {
    vec3 ray = normalize(worldRay);
    float far = Span * 0.5;
    float ground = far;
    float depth = texelFetch(SceneDepth, min(ivec2(gl_FragCoord.xy), textureSize(SceneDepth, 0) - 1), 0).r;
    if (depth < 0.999999) {
        vec4 at = InverseProjection * vec4(screenUV * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
        ground = length(at.xyz / at.w);
    } else if (DhDepthParams.x > 0.5) {
        ivec2 size = textureSize(DhDepth, 0);
        float dh = texelFetch(DhDepth, min(ivec2(screenUV * vec2(size)), size - 1), 0).r;
        bool land = DhDepthParams.w > 0.5 ? dh > 0.000001 : dh < 0.999999;
        if (land) ground = dhAhead(dh) / max(dot(ray, Forward), 0.05);
    }
    // The stretch of the line between the fog's lowest and highest.
    float from = Clear;
    float to = min(ground, far);
    if (abs(ray.y) > 0.0001) {
        float a = (Slab.x - Eye.y) / ray.y;
        float b = (Slab.y - Eye.y) / ray.y;
        from = max(from, min(a, b));
        to = min(to, max(a, b));
    } else if (Eye.y > Slab.y || Eye.y < Slab.x) {
        discard;
    }
    if (to <= from) discard;
    float jitter = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    // Closer together at both ends: from a ridge the fog lies at the line's far end, from inside it at its near one, and
    // along level ground it may be either.
    float sum = 0.0;
    int steps = int(Steps);
    for (int i = 0; i < steps; i++) {
        float s = (float(i) + jitter) / Steps;
        sum += 6.0 * s * (1.0 - s) * fogAt(Eye + ray * mix(from, to, s * s * (3.0 - 2.0 * s)));
    }
    float alpha = (1.0 - exp(-sum * (to - from) / Steps * Thick)) * Most;
    if (alpha < 0.003) discard;
    float sun = max(dot(ray, SunDir), 0.0);
    fragColor = vec4(FogTint + SunTint * pow(sun, 5.0), alpha);
}
