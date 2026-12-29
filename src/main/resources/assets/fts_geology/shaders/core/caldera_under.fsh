#version 150

// The ash that stands behind glass, water or ice laid under them, as the game would have drawn it had it been there
// before them (ClientCalderaPreview.behindSeeThrough). The see-through blocks are laid over what was drawn before them
// by "over" blending, each with its own cover a, and the frame's alpha was cleared before them, so after them it holds
// how much they cover all together: what shows through them of what lies behind is (1 - alpha) of it. The ash behind
// them, drawn at the ash's own size (Cloud, its colour already multiplied by its cover), goes in between: the picture
// as it is (Scene) gains (1 - alpha) times the ash, and loses (1 - alpha) times what the ash hides of the picture as it
// was before the see-through blocks (Before). Tinted glass darkens it as it darkens all behind it; clear glass hardly.
in vec2 screenUV;
uniform sampler2D Cloud;
uniform sampler2D Scene;
uniform sampler2D Before;
uniform sampler2D SceneDepth;   // the level's depth before the see-through blocks
uniform sampler2D NearDepth;    // and after them
out vec4 fragColor;

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    if (texelFetch(NearDepth, pixel, 0).r >= texelFetch(SceneDepth, pixel, 0).r) discard;
    vec4 ash = texture(Cloud, screenUV);
    if (ash.a < 0.002) discard;
    vec4 now = texelFetch(Scene, pixel, 0);
    float through = 1.0 - clamp(now.a, 0.0, 1.0);
    vec3 was = texelFetch(Before, pixel, 0).rgb;
    fragColor = vec4(max(now.rgb + through * (ash.rgb - clamp(ash.a, 0.0, 1.0) * was), vec3(0.0)), now.a);
}
