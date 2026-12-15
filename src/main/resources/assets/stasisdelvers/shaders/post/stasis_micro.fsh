#version 330
#extension GL_ARB_separate_shader_objects : require

// The GPU profiler's microbenchmarks (client/profile/Micro.java, docs/gpu-profile.md): one full-screen pass into an
// offscreen target, timed with GPU timestamps, one variant per define. They describe the GPU apart from the Stasis
// shader: old GPUs often spill dynamically indexed uniform arrays (the StasisData block is 20 KB, vec4 D[1280], as in
// stasis.fsh) and may fetch from the 1024x5 data texture faster (Isaarlk, 2026-12-14). 64 reads a pixel each; the
// result depends on every read so the compiler can't drop them. The data is all zeros (the compiler can't know).
//   MICRO_UBO_DYNAMIC   D[i] with i from the pixel position and the loop counter (not foldable)
//   MICRO_UBO_CONSTANT  D[i] with constant i (the loop unrolls to constant indices)
//   MICRO_TEXTURE       texelFetch + the float unpack of stasis.fsh's DATA_TEXTURE path, the same indices as dynamic
//   MICRO_ALU           64 rounds of sin/fract arithmetic, no memory
//   MICRO_BROKEN        doesn't compile (-Dstasis.profile.failMicro=true: tests the failure path)

// (each variant declares only what it reads, and Micro's layout for it lists only that)
#ifdef MICRO_TEXTURE
uniform sampler2D DataSampler;
#endif
#if defined(MICRO_UBO_DYNAMIC) || defined(MICRO_UBO_CONSTANT)
layout(std140) uniform StasisData {
    vec4 D[1280];
};
#endif

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

#ifdef MICRO_BROKEN
#error stasis_micro: compile failure forced by stasis.profile.failMicro
#endif

#ifdef MICRO_TEXTURE
float unpackTexel(int i) {
    uvec4 b = uvec4(round(texelFetch(DataSampler, ivec2(i & 1023, i >> 10), 0) * 255.0));
    return uintBitsToFloat(b.r | (b.g << 8) | (b.b << 16) | (b.a << 24));
}
#endif

void main() {
    int px = int(gl_FragCoord.x), py = int(gl_FragCoord.y);
    int base = (px ^ (py * 3)) & 63;
    float s = 0.0;
#if defined(MICRO_UBO_DYNAMIC)
    for (int i = 0; i < 64; i++) {
        int k = (base + i * 19) % 1280;
        s += D[k][i & 3];
    }
#elif defined(MICRO_UBO_CONSTANT)
    for (int i = 0; i < 64; i++) s += D[i * 19][i & 3] * (1.0 + float(i) * texCoord.x);
#elif defined(MICRO_TEXTURE)
    for (int i = 0; i < 64; i++) {
        int k = (base + i * 19 * 4) % 5120;
        s += unpackTexel(k);
    }
#else
    float x = texCoord.x + texCoord.y;
    for (int i = 0; i < 64; i++) {
        x = fract(sin(x * 12.9898 + float(i)) * 43758.5453) + x * 0.5;
        s += x;
    }
#endif
    fragColor = vec4(fract(s), texCoord, 1.0);
}
