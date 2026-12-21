package app.trosic.ui.amll.graphics

/**
 * Additional GLSL ES 2.0 gradient styles that sit alongside the three AMLL ports in
 * [AmllBackgroundShaders]. These are original shaders (not AMLL ports) but they follow the
 * same contract so every palette works with every style:
 *
 * - `u_colors[4]` are the four palette colours in OkLab, all mixing happens in OkLab
 * - `u_time` is the flow clock (already scaled by Flow Speed / paused state)
 * - `u_seed` is a composition seed (vec3, components roughly 0..5) that offsets every style
 * - Styles listed in [AmllBackgroundView]'s lightness-sorted set receive `u_colors` ordered
 *   brightest -> deepest (the renderer sorts on the CPU and cross-fades the sorted set, so a
 *   palette change never pops). Those shaders can rely on `u_colors[3]` being the deepest tone.
 * - `u_enableDithering` toggles the same interleaved-gradient-noise dither AMLL uses
 *
 * Everything is kept low-frequency and soft-edged on purpose: these sit behind lyrics.
 */
object ExtraBackgroundShaders {

    private const val COMMON_PRELUDE = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif

        uniform vec2 u_resolution;
        uniform float u_time;
        uniform vec3 u_colors[4];
        uniform vec3 u_seed;
        uniform int u_enableDithering;

        const float TAU = 6.28318530718;

        float encodeSrgb(float channel) {
            return channel <= 0.0031308
                ? 12.92 * channel
                : 1.055 * pow(max(channel, 0.0), 1.0 / 2.4) - 0.055;
        }

        vec3 okLabToSrgb(vec3 color) {
            float lRoot = color.x + 0.3963377774 * color.y + 0.2158037573 * color.z;
            float mRoot = color.x - 0.1055613458 * color.y - 0.0638541728 * color.z;
            float sRoot = color.x - 0.0894841775 * color.y - 1.2914855480 * color.z;
            float l = lRoot * lRoot * lRoot;
            float m = mRoot * mRoot * mRoot;
            float s = sRoot * sRoot * sRoot;
            vec3 linearColor = vec3(
                4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
                -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
                -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
            );
            return vec3(
                encodeSrgb(linearColor.r),
                encodeSrgb(linearColor.g),
                encodeSrgb(linearColor.b)
            );
        }

        float interleavedGradientNoise(vec2 position) {
            return fract(
                52.9829189 * fract(dot(position, vec2(0.06711056, 0.00583715)))
            );
        }

        // sin-free hashes: stable across mobile GPUs
        float hash21(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * 0.1031);
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.x + p3.y) * p3.z);
        }

        vec2 hash22(vec2 p) {
            vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
            p3 += dot(p3, p3.yzx + 33.33);
            return fract((p3.xx + p3.yz) * p3.zy);
        }

        float valueNoise(vec2 p) {
            vec2 cell = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            float a = hash21(cell);
            float b = hash21(cell + vec2(1.0, 0.0));
            float c = hash21(cell + vec2(0.0, 1.0));
            float d = hash21(cell + vec2(1.0, 1.0));
            return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
        }

        float fbm(vec2 p) {
            float sum = 0.0;
            float amp = 0.5;
            for (int i = 0; i < 4; i++) {
                sum += amp * valueNoise(p);
                p = p * 2.03 + vec2(17.3, 9.1);
                amp *= 0.5;
            }
            return sum / 0.9375;
        }

        vec2 rotate2d(vec2 p, float angle) {
            float s = sin(angle);
            float c = cos(angle);
            return vec2(p.x * c - p.y * s, p.x * s + p.y * c);
        }

        vec3 paletteColor(float index) {
            float k = mod(index, 4.0);
            if (k < 0.5) return u_colors[0];
            if (k < 1.5) return u_colors[1];
            if (k < 2.5) return u_colors[2];
            return u_colors[3];
        }

        // Open 4-stop ramp a -> b -> c -> d for t in [0, 1]
        vec3 ramp4(vec3 a, vec3 b, vec3 c, vec3 d, float t) {
            float x = clamp(t, 0.0, 1.0) * 3.0;
            vec3 color = mix(a, b, smoothstep(0.0, 1.0, x));
            color = mix(color, c, smoothstep(1.0, 2.0, x));
            color = mix(color, d, smoothstep(2.0, 3.0, x));
            return color;
        }

        // Closed 4-stop loop a -> b -> c -> d -> a for any t (period 1)
        vec3 loop4(vec3 a, vec3 b, vec3 c, vec3 d, float t) {
            float x = fract(t) * 4.0;
            float f = fract(x);
            f = f * f * (3.0 - 2.0 * f);
            if (x < 1.0) return mix(a, b, f);
            if (x < 2.0) return mix(b, c, f);
            if (x < 3.0) return mix(c, d, f);
            return mix(d, a, f);
        }

        // Gentle glow lift used by the dark-sky styles so palette colours read as light
        vec3 glow(vec3 lab) {
            return vec3(min(lab.x * 1.12 + 0.03, 0.92), lab.y * 1.15, lab.z * 1.15);
        }

        vec4 finish(vec3 srgb) {
            if (u_enableDithering == 1) {
                vec2 position = gl_FragCoord.xy + u_seed.xy * 97.0;
                vec3 noise = vec3(
                    interleavedGradientNoise(position),
                    interleavedGradientNoise(position + vec2(17.0, 59.0)),
                    interleavedGradientNoise(position + vec2(71.0, 23.0))
                );
                srgb += (noise - 0.5) / 255.0;
            }
            return vec4(clamp(srgb, 0.0, 1.0), 1.0);
        }
    """

    /** Classic linear gradient: four stops along a slowly swaying axis. */
    const val LINEAR_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            vec2 p = uv - 0.5;
            float angle = 0.35 * sin(u_time * 0.07 + u_seed.x) + (u_seed.y - 2.5) * 0.12;
            vec2 axis = vec2(sin(angle), cos(angle));
            vec2 across = vec2(axis.y, -axis.x);
            float t = 0.5 - dot(p, axis) * 0.92;
            t += 0.045 * sin(dot(p, across) * 3.2 + u_time * 0.23 + u_seed.z);
            t += 0.05 * sin(u_time * 0.11 + u_seed.y);
            vec3 lab = ramp4(u_colors[0], u_colors[1], u_colors[3], u_colors[2], t);
            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Radial glow: brightest stop at a drifting core, deepest stop at the edges (sorted colours). */
    const val HALO_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 p = (gl_FragCoord.xy - 0.5 * u_resolution) / u_resolution.y;
            vec2 center = vec2(
                0.10 * sin(u_time * 0.13 + u_seed.x),
                0.12 + 0.12 * cos(u_time * 0.11 + u_seed.y)
            );
            vec2 q = (p - center) * vec2(1.0, 0.82);
            float d = length(q);
            d += 0.07 * (valueNoise(p * 2.2 + vec2(u_time * 0.05, -u_time * 0.04) + u_seed.xy) - 0.5);
            d += 0.025 * sin(u_time * 0.35 + u_seed.z);
            float t = smoothstep(0.0, 0.9, d);
            vec3 lab = ramp4(u_colors[0], u_colors[1], u_colors[2], u_colors[3], t);
            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Conic sweep: the four stops rotate around a soft, twisting centre. */
    const val PRISM_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 p = (gl_FragCoord.xy - 0.5 * u_resolution) / u_resolution.y;
            vec2 center = vec2(
                0.09 * sin(u_time * 0.09 + u_seed.x),
                0.10 * cos(u_time * 0.07 + u_seed.y)
            );
            vec2 q = p - center;
            if (abs(q.x) < 0.00001) q.x = 0.00001;
            float radius = length(q);
            float angle = atan(q.y, q.x) / TAU + 0.5;
            angle += u_time * 0.018 + u_seed.z * 0.1;
            angle += 0.22 * radius * sin(u_time * 0.1 + u_seed.x);
            vec3 lab = loop4(u_colors[0], u_colors[1], u_colors[3], u_colors[2], angle);
            vec3 mean = (u_colors[0] + u_colors[1] + u_colors[2] + u_colors[3]) * 0.25;
            lab = mix(mean, lab, smoothstep(0.0, 0.42, radius));
            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Northern-light curtains hanging over a darkened sky built from the deepest stop (sorted colours). */
    const val AURORA_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);

            vec3 deep = u_colors[3];
            vec3 lab = deep * vec3(0.62, 0.8, 0.8);
            lab = mix(lab, deep * vec3(0.9, 1.0, 1.0), smoothstep(0.1, -0.5, p.y) * 0.6);

            for (int i = 0; i < 4; i++) {
                float fi = float(i);
                float x = p.x * 2.4 + fi * 1.9 + u_seed.x;
                float sway =
                    0.55 * sin(x * 1.25 + u_time * 0.21 + fi * 2.1) +
                    0.30 * sin(x * 2.70 - u_time * 0.16 + fi * 0.7 + u_seed.y) +
                    0.15 * sin(x * 5.30 + u_time * 0.31 + fi * 4.2);
                float base = -0.22 + 0.15 * fi + 0.10 * sway;
                float dy = p.y - base;
                float band = smoothstep(-0.07, 0.03, dy) * exp(-max(dy, 0.0) * 3.4);
                float rays = 0.58 + 0.42 * valueNoise(
                    vec2(p.x * 9.0 + sway * 1.6 + fi * 13.0, u_time * 0.10 + fi * 3.0)
                );
                float weight = band * rays * (0.9 - 0.12 * fi);
                lab = mix(lab, glow(paletteColor(mod(fi, 3.0))), clamp(weight, 0.0, 1.0));
            }

            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Folded satin: one warped field folded back and forth through the four stops. */
    const val SILK_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5) * 1.7;
            p = rotate2d(p, 0.55 + (u_seed.x - 2.5) * 0.25);
            float t = u_time * 0.16;

            float field =
                p.y * 1.35 +
                0.55 * sin(p.x * 1.9 + t + 1.2 * sin(p.y * 1.3 - t * 0.7 + u_seed.y)) +
                0.22 * sin(p.x * 4.1 - t * 1.3 + sin(p.y * 2.0 + t) + u_seed.z);
            float phase = field * 1.5 + 0.4 * sin(t * 0.5);
            float fold = 0.5 + 0.5 * sin(phase);
            vec3 lab = ramp4(u_colors[2], u_colors[0], u_colors[3], u_colors[1], fold);

            // Sheen along the folds: brighten where the fold turns over
            float sheen = cos(phase);
            lab.x = clamp(lab.x * (1.0 + 0.06 * sheen) + 0.012 * sheen * sheen, 0.0, 1.0);

            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Marbled liquid: two domain-warped noise fields drive a four-corner mix. */
    const val LIQUID_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
            float t = u_time * 0.07;

            vec2 q = p * 1.45 + u_seed.xy * 3.0;
            vec2 warp = vec2(
                fbm(q + vec2(0.0, t)),
                fbm(q + vec2(5.2, -t * 0.8) + 1.7)
            );
            float n1 = fbm(q + 1.9 * warp + vec2(t * 0.4, 0.0));
            float n2 = fbm(q * 0.8 - 1.5 * warp.yx + vec2(3.1, t * 0.5));

            float h = smoothstep(0.28, 0.72, n1);
            float v = smoothstep(0.30, 0.70, n2);
            vec3 lab = mix(
                mix(u_colors[0], u_colors[1], h),
                mix(u_colors[2], u_colors[3], h),
                v
            );
            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Bokeh: soft out-of-focus discs in the palette colours drifting up a dark field (sorted colours). */
    const val ORBS_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);

            vec3 deep = u_colors[3];
            vec3 lab = mix(deep * vec3(0.55, 0.75, 0.75), deep * vec3(0.8, 0.95, 0.95), uv.y);

            for (int i = 0; i < 9; i++) {
                float fi = float(i);
                vec2 h = hash22(vec2(fi * 7.31 + 1.0, fi * 3.17 + 2.0) + floor(u_seed.xy * 10.0));
                float h3 = hash21(vec2(fi * 5.13 + 4.0, 9.7) + floor(u_seed.yz * 10.0));
                float rise = fract(h.y + u_time * (0.006 + 0.010 * h3));
                vec2 center = vec2(
                    (h.x - 0.5) * aspect * 1.25 + 0.05 * sin(u_time * (0.12 + 0.2 * h3) + fi * 1.7),
                    rise * 1.5 - 0.75
                );
                float r = 0.09 + 0.15 * h3;
                float d = length(p - center);
                float disc = smoothstep(r, r * 0.72, d) * (0.30 + 0.30 * h.x);
                float halo = 0.22 * exp(-(d * d) / (r * r * 2.2));
                float edgeFade = smoothstep(0.0, 0.12, rise) * smoothstep(1.0, 0.88, rise);
                float breathe = 0.82 + 0.18 * sin(u_time * (0.25 + 0.3 * h.x) + fi * 2.3);
                float weight = clamp((disc + halo) * edgeFade * breathe, 0.0, 1.0);
                lab = mix(lab, glow(paletteColor(fi)), weight);
            }

            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """

    /** Deep-space clouds in the palette colours with a faint twinkling star field (sorted colours). */
    const val NEBULA_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);
            float t = u_time * 0.035;

            vec3 deep = u_colors[3];
            vec3 lab = deep * vec3(0.5, 0.75, 0.75);

            vec2 q = p * 1.7 + u_seed.xy * 2.0;
            float n1 = fbm(q + vec2(t, 0.0));
            float n2 = fbm(q * 1.35 + vec2(7.0, -t * 0.8) + n1 * 0.9);
            float n3 = fbm(q * 0.75 + vec2(-t * 0.6, 20.0) + n2 * 0.7);

            lab = mix(lab, u_colors[2], smoothstep(0.38, 0.86, n3) * 0.80);
            lab = mix(lab, u_colors[1], smoothstep(0.42, 0.88, n2) * 0.70);
            lab = mix(lab, glow(u_colors[0]), smoothstep(0.50, 0.92, n1) * 0.75);

            vec3 color = okLabToSrgb(lab);

            // Sparse stars on a fixed pixel-independent grid, dimmed inside bright clouds
            vec2 grid = gl_FragCoord.xy / (u_resolution.y / 85.0);
            vec2 cell = floor(grid);
            vec2 local = fract(grid) - 0.5;
            float present = step(0.972, hash21(cell + floor(u_seed.xy * 10.0)));
            vec2 jitter = (hash22(cell + 3.0) - 0.5) * 0.6;
            float twinkleSeed = hash21(cell + 11.0);
            float twinkle = 0.55 + 0.45 * sin(u_time * (0.6 + 1.4 * twinkleSeed) + twinkleSeed * 40.0);
            float star = present * smoothstep(0.20, 0.0, length(local - jitter)) * twinkle;
            color += vec3(0.95, 0.97, 1.0) * star * 0.42 * (1.0 - 0.6 * smoothstep(0.4, 0.9, n1));

            gl_FragColor = finish(color);
        }
    """

    /** Layered tides: four soft-edged wave bands stacked like cut paper. */
    const val TIDES_FRAGMENT = COMMON_PRELUDE + """
        void main() {
            vec2 uv = gl_FragCoord.xy / u_resolution;
            float aspect = u_resolution.x / max(u_resolution.y, 1.0);
            float x = (uv.x - 0.5) * aspect;

            vec3 lab = u_colors[0];
            for (int i = 1; i < 4; i++) {
                float fi = float(i);
                float level = 1.0 - fi * 0.25;
                float dir = mod(fi, 2.0) < 0.5 ? -1.0 : 1.0;
                float wave =
                    0.050 * sin(x * (2.4 + fi * 0.9) + dir * u_time * (0.16 + 0.04 * fi) + u_seed.x * fi) +
                    0.026 * sin(x * (5.2 + fi * 1.3) - dir * u_time * (0.23 + 0.03 * fi) + u_seed.y + fi * 1.3) +
                    0.020 * sin(u_time * 0.12 + fi * 2.0 + u_seed.z);
                float edge = level + wave;
                float softness = 0.045 + 0.02 * fi;
                float below = smoothstep(edge + softness, edge - softness, uv.y);
                vec3 layer = i == 1 ? u_colors[1] : (i == 2 ? u_colors[3] : u_colors[2]);
                // Thin lit crest along each wave edge
                float crest = exp(-pow((uv.y - edge) / (softness * 0.9), 2.0)) * 0.035;
                lab = mix(lab, layer, below);
                lab.x = clamp(lab.x + crest, 0.0, 1.0);
            }

            gl_FragColor = finish(okLabToSrgb(lab));
        }
    """
}
