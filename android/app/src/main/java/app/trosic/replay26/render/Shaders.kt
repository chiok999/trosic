package app.trosic.replay26.render

/** GLSL ES 3.00 port of the film's shaders. "#version" must stay the very first characters. */
internal object Shaders {
    const val VERTEX = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
in vec3 in_corner; in vec3 in_dir;
in vec3 i_pos; in vec3 i_scale; in vec3 i_rot; in vec3 i_tint; in float i_tex;
in vec4 i_uv; in vec3 i_mat;
uniform mat4 view_proj; uniform mat4 light_vp; uniform int kind;
out vec3 v_world; out vec3 v_normal; out vec3 v_local; out vec3 v_lnormal;
out vec3 v_tint; flat out float v_tex; out vec4 v_uv; out vec3 v_mat; out vec4 v_light;

mat3 rotation(vec3 r) {
    vec3 c = cos(r), s = sin(r);
    mat3 rx = mat3(1,0,0,  0,c.x,s.x,  0,-s.x,c.x);
    mat3 ry = mat3(c.y,0,-s.y,  0,1,0,  s.y,0,c.y);
    mat3 rz = mat3(c.z,s.z,0,  -s.z,c.z,0,  0,0,1);
    return rz * ry * rx;
}

void main() {
    vec3 half_size = i_scale * .5;
    vec3 local, ln;
    if (kind == 0) {
        float r = min(i_mat.x, min(half_size.x, min(half_size.y, half_size.z)));
        local = in_corner * (half_size - r) + in_dir * r;
        ln = in_dir;
    } else if (kind == 1) {
        local = in_dir * half_size;
        ln = normalize(in_dir / max(half_size, vec3(1e-4)));
    } else {
        local = in_corner * half_size;
        ln = in_dir;
    }
    mat3 m = rotation(i_rot);
    v_world = m * local + i_pos;
    v_normal = m * ln;
    v_local = local / max(i_scale, vec3(1e-4));
    v_lnormal = ln;
    v_tint = i_tint; v_tex = i_tex; v_uv = i_uv; v_mat = i_mat;
    v_light = light_vp * vec4(v_world + v_normal * .025, 1);
    gl_Position = view_proj * vec4(v_world, 1);
}"""
    const val FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
in vec3 v_world; in vec3 v_normal; in vec3 v_local; in vec3 v_lnormal;
in vec3 v_tint; flat in float v_tex; in vec4 v_uv; in vec3 v_mat; in vec4 v_light;
uniform sampler2DArray art; uniform sampler2DShadow shadow_map;
uniform vec3 eye; uniform vec3 light_dir; uniform float ambient; uniform int kind;
uniform float shadow_strength; uniform vec2 fog;
out vec4 frag;

uniform vec3 bg_top; uniform vec3 bg_bottom; uniform vec2 resolution; uniform float vignette;
vec3 background() {
    vec2 p = gl_FragCoord.xy / resolution;
    vec3 c = mix(bg_bottom, bg_top, smoothstep(0.0, 1.0, p.y));
    float spot = 1.0 - smoothstep(0.0, .85, length((p - vec2(.5, .55)) * vec2(.8, 1.25)));
    c = mix(c, c + (1.0 - c) * .16, spot);
    float edge = smoothstep(.35, .95, length((p - .5) * vec2(.9, 1.1)));
    return c * (1.0 - vignette * edge);
}
float shadow() {
    vec3 p = v_light.xyz / v_light.w * .5 + .5;
    if (p.z > 1.0 || any(lessThan(p.xy, vec2(0.0))) || any(greaterThan(p.xy, vec2(1.0)))) return 1.0;
    // Four hardware-filtered compare taps: the shadow texture is LINEAR with
    // COMPARE_REF_TO_TEXTURE, so each tap already blends four depth tests,
    // giving roughly the old 3x3 footprint for half the texture fetches.
    vec2 texel = 1.0 / vec2(textureSize(shadow_map, 0)) * .65;
    float depth = p.z - .0009;
    float sum = texture(shadow_map, vec3(p.xy + vec2(-texel.x, -texel.y), depth));
    sum += texture(shadow_map, vec3(p.xy + vec2(texel.x, -texel.y), depth));
    sum += texture(shadow_map, vec3(p.xy + vec2(-texel.x, texel.y), depth));
    sum += texture(shadow_map, vec3(p.xy + vec2(texel.x, texel.y), depth));
    return sum * .25;
}

void main() {
    // Fully emissive tiles (v_mat.y is the glow/emissive mix) ignore lighting,
    // so their shadow lookup would be discarded anyway.
    float sh = 1.0;
    if (v_mat.y <= .999) sh = shadow();
    float dist = length(eye - v_world);
    float haze = smoothstep(fog.x, fog.y, dist);
    if (kind == 3) {
        vec3 c = background() * (1.0 - .34 * shadow_strength * (1.0 - sh) * (1.0 - haze));
        frag = vec4(c, 1);
        return;
    }
    vec3 n = normalize(v_normal);
    vec3 view = normalize(eye - v_world);
    vec3 l = normalize(-light_dir);
    float gloss = v_mat.z;
    vec3 base = v_tint;
    float sheen = 0.0;

    if (kind == 2) {                                    // vinyl record
        float r = length(v_local.xy) * 2.0;
        if (r < .36 && v_tex >= 0.0 && v_lnormal.z > .5) {
            base = texture(art, vec3(v_local.xy / .36 + .5, v_tex)).rgb;
            if (r < .035) base = vec3(.02);
        } else {
            float groove = .5 + .5 * sin(r * 330.0);
            float a = atan(v_local.y, v_local.x);
            sheen = pow(abs(cos(a - .9)), 14.0) * (.20 + .10 * groove) * step(.38, r);
            base = v_tint * (.75 + .45 * groove);
        }
    } else if (v_tex >= 0.0) {
        vec2 uv = v_uv.xy + clamp(v_local.xy + .5, .002, .998) * v_uv.zw;
        vec3 tex = texture(art, vec3(uv, v_tex)).rgb;
        float face = smoothstep(.55, .9, v_lnormal.z);
        base = mix(tex * .55, tex, face) * v_tint;
    }

    float diffuse = max(dot(n, l), 0.0);
    float lit_shadow = mix(1.0, sh, shadow_strength);
    float hemi = .5 + .5 * n.y;
    vec3 col = base * (ambient * (.86 + .14 * hemi) + (1.05 - ambient) * diffuse * lit_shadow
                       + .10 * max(dot(n, view), 0.0));
    float spec = pow(max(dot(reflect(-l, n), view), 0.0), mix(12.0, 90.0, gloss)) * gloss * .75;
    float rim = pow(1.0 - clamp(dot(n, view), 0.0, 1.0), 3.0) * gloss * .45;
    col += (spec * lit_shadow + rim) * vec3(1.0, .97, .92) + sheen;
    col = mix(col, base, v_mat.y);
    frag = vec4(mix(col, background(), haze), 1);
}"""
    const val SHADOW_FRAGMENT = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
void main() {}"""
    const val BACKGROUND = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
out vec4 frag;
uniform vec3 bg_top; uniform vec3 bg_bottom; uniform vec2 resolution; uniform float vignette;
vec3 background() {
    vec2 p = gl_FragCoord.xy / resolution;
    vec3 c = mix(bg_bottom, bg_top, smoothstep(0.0, 1.0, p.y));
    float spot = 1.0 - smoothstep(0.0, .85, length((p - vec2(.5, .55)) * vec2(.8, 1.25)));
    c = mix(c, c + (1.0 - c) * .16, spot);
    float edge = smoothstep(.35, .95, length((p - .5) * vec2(.9, 1.1)));
    return c * (1.0 - vignette * edge);
}
void main() { frag = vec4(background(), 1.0); }"""
    const val SCREEN_VERTEX = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
void main() { vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2); gl_Position = vec4(p * 2.0 - 1.0, 0, 1); }"""
    const val POST = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
uniform sampler2D scene; uniform vec2 resolution; uniform float punch; uniform float aberration;
out vec4 frag;
void main() {
    vec2 uv = gl_FragCoord.xy / resolution;
    uv = (uv - .5) / (1.0 + punch) + .5;
    // The RGB split is only non-zero for a fraction of a second around cuts;
    // every other frame needs just the one centre sample.
    if (aberration == 0.0) {
        frag = vec4(texture(scene, uv).rgb, 1.0);
        return;
    }
    vec2 d = (uv - .5) * aberration;
    frag = vec4(texture(scene, uv + d).r, texture(scene, uv).g, texture(scene, uv - d).b, 1.0);
}"""
    const val OVERLAY = """#version 300 es
precision highp float;
precision highp int;
precision highp sampler2DArray;
precision highp sampler2DShadow;
uniform sampler2D layer; uniform vec2 resolution;
out vec4 frag;
void main() {
    vec2 uv = gl_FragCoord.xy / resolution;
    frag = texture(layer, vec2(uv.x, 1.0 - uv.y));
}"""
}
