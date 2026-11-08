#version 150

// The sky under a caldera's ash (ClientAshSky), one quad over the whole screen.
// Pass 0, straight after the sky: the fog's colour laid over the sky as opaque as the ash is thick (Share), which takes
// out the sun, the moon, the stars and the sky's blue; and in it, under the veil (Layer), an overcast of ash at
// LayerHeight, a flat sheet of soft noise drifting slowly, its patches darker and paler, thinned to streaks where the
// veil is thin, and fading into the fog towards the horizon.
// Pass 1, after the level under a shader pack: the whole picture multiplied by AshColor, dimmed and a little browned.

in vec3 worldRay;
uniform int Pass;
uniform float EyeY;
uniform float LayerHeight;
uniform vec2 LayerOffset;   // the eye and the drift over the sheet, in noise cells, kept under 256
uniform float LayerScale;   // blocks a noise cell
uniform float Share;
uniform float Layer;
uniform vec3 SkyFogColor;   // not FogColor: the game fills a uniform of that name itself at every draw
uniform vec3 AshColor;
out vec4 fragColor;

// A hash without sines, whose sums stay exact on every card for the few thousand cells read here.
float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

// Value noise repeating every `period` cells, so the offset can be wrapped without a seam.
float noise(vec2 p, float period) {
    vec2 i = floor(p), f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(mod(i, period));
    float b = hash(mod(i + vec2(1.0, 0.0), period));
    float c = hash(mod(i + vec2(0.0, 1.0), period));
    float d = hash(mod(i + vec2(1.0, 1.0), period));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p) {
    float sum = 0.0, weight = 0.5, period = 256.0;
    for (int k = 0; k < 4; k++) {
        sum += weight * noise(p, period);
        p *= 2.0;
        period *= 2.0;
        weight *= 0.5;
    }
    return sum / 0.9375;
}

void main() {
    if (Pass == 1) {
        fragColor = vec4(AshColor, 1.0);
        return;
    }
    vec3 ray = normalize(worldRay);
    vec3 colour = SkyFogColor;
    float alpha = Share;
    float above = LayerHeight - EyeY;
    if (Layer > 0.002 && abs(ray.y) > 0.003 && ray.y * above > 0.0) {
        float t = min(above / ray.y, 400000.0);
        vec2 at = LayerOffset + ray.xz * t / LayerScale;
        float n = fbm(at);
        // A second, finer read: the billows' lumps on the deck, so it reads as cloud and not as a tinted sky.
        float lump = fbm(at * 3.0 + vec2(17.3, 4.1));
        // Far off, towards the horizon, the sheet is lost in the haze under it.
        float near = exp(-t / 60000.0) * smoothstep(0.0, 0.10, abs(ray.y));
        // Thick, a broken overcast all over, a few rifts in it; thin, only its thicker streaks.
        float body = n * 0.75 + lump * 0.25;
        float cover = smoothstep(0.55 - 0.45 * Layer, 0.78 - 0.25 * Layer, body);
        float seen = cover * near * min(1.0, Layer * 1.6);
        // Lit from over it: the thick of each lump paler, its thin edges and the rifts' walls dark; the ash's brown
        // in it. Against the darkened sky behind it the deck stands out as a ceiling of ash.
        float relief = smoothstep(0.35, 0.9, lump) - 0.5 * (1.0 - cover);
        vec3 sheet = AshColor * mix(0.62, 1.55, clamp(0.5 * n + 0.6 * relief, 0.0, 1.0));
        colour = mix(colour * 0.82, sheet, seen * 0.95);
        alpha = max(alpha, seen * 0.92);
    }
    fragColor = vec4(colour, alpha);
}
