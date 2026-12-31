package io.github.pureshop.ui.glass

/**
 * AGSL liquid-glass shaders (Android 13+): SDF rounded-capsule refraction with 7-band chromatic
 * dispersion, additive touch bloom, and directional specular rim lighting (adapted from PureDuPan
 * / ForbidAd4TieBa / miuix-blur, Apache-2.0 / MIT).
 */
object GlassShaders {
    const val LENS_AGSL: String =
        "uniform shader content;\n" +
            "uniform float2 size;\n" +
            "uniform float2 offset;\n" +
            "uniform float radius;\n" +
            "uniform float bevel;\n" +
            "uniform float refraction;\n" +
            "uniform float depth;\n" +
            "uniform float dispersion;\n" +
            "uniform float2 sampleLo;\n" +
            "uniform float2 sampleHi;\n" +
            "float roundedSDF(float2 p, float2 halfSize, float r) {\n" +
            "    float2 q = abs(p) - halfSize + r;\n" +
            "    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;\n" +
            "}\n" +
            "float2 normalSDF(float2 p, float2 halfSize, float r) {\n" +
            "    float2 q = abs(p) - halfSize + r;\n" +
            "    float2 positive = max(q, float2(0.0));\n" +
            "    if (length(positive) > 0.0001) return sign(p) * positive / length(positive);\n" +
            "    float axis = step(q.y, q.x);\n" +
            "    return sign(p) * float2(axis, 1.0 - axis);\n" +
            "}\n" +
            "half4 samplePage(float2 p) {\n" +
            "    return content.eval(clamp(p, sampleLo, sampleHi));\n" +
            "}\n" +
            "half4 main(float2 coord) {\n" +
            "    float2 halfSize = max(size * 0.5, float2(0.5));\n" +
            "    float2 p = coord + offset - halfSize;\n" +
            "    float sd = roundedSDF(p, halfSize, radius);\n" +
            "    if (bevel <= 0.001 || abs(refraction) <= 0.001 || -sd >= bevel) return samplePage(coord);\n" +
            "    float edge = clamp(1.0 + min(sd, 0.0) / bevel, 0.0, 1.0);\n" +
            "    float amount = (1.0 - sqrt(max(0.0, 1.0 - edge * edge))) * refraction;\n" +
            "    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));\n" +
            "    float2 grad = normalSDF(p, halfSize, gradRadius) + depth * p / max(length(p), 0.0001);\n" +
            "    grad /= max(length(grad), 0.0001);\n" +
            "    float2 refracted = coord + amount * grad;\n" +
            "    if (dispersion <= 0.001) return samplePage(refracted);\n" +
            "    float intensity = dispersion * (p.x * p.y) / (halfSize.x * halfSize.y);\n" +
            "    float2 spread = amount * grad * intensity;\n" +
            "    half4 red = samplePage(refracted + spread);\n" +
            "    half4 orange = samplePage(refracted + spread * (2.0 / 3.0));\n" +
            "    half4 yellow = samplePage(refracted + spread * (1.0 / 3.0));\n" +
            "    half4 green = samplePage(refracted);\n" +
            "    half4 cyan = samplePage(refracted - spread * (1.0 / 3.0));\n" +
            "    half4 blue = samplePage(refracted - spread * (2.0 / 3.0));\n" +
            "    half4 purple = samplePage(refracted - spread);\n" +
            "    return half4(\n" +
            "        (red.r + orange.r + yellow.r) / 3.5 + purple.r / 7.0,\n" +
            "        orange.g / 7.0 + (yellow.g + green.g + cyan.g) / 3.5,\n" +
            "        (cyan.b + blue.b + purple.b) / 3.0,\n" +
            "        (red.a + orange.a + yellow.a + green.a + cyan.a + blue.a + purple.a) / 7.0\n" +
            "    );\n" +
            "}\n"

    const val BLOOM_AGSL: String =
        "uniform float alpha;\n" +
            "uniform float radius;\n" +
            "uniform float2 position;\n" +
            "half4 main(float2 coord) {\n" +
            "    float d = distance(coord, position);\n" +
            "    half a = half(alpha * (1.0 - smoothstep(radius * 0.5, radius, d)));\n" +
            "    return half4(a, a, a, a);\n" +
            "}\n"

    const val RIM_AGSL: String =
        "uniform float2 size;\n" +
            "uniform float strokeWidth;\n" +
            "uniform float blurRadius;\n" +
            "uniform float2 direction;\n" +
            "uniform float alpha;\n" +
            "half4 main(float2 point) {\n" +
            "    float2 halfSize = size * 0.5;\n" +
            "    float radius = min(halfSize.x, halfSize.y);\n" +
            "    float2 centered = point - halfSize;\n" +
            "    float2 q = abs(centered) - halfSize + radius;\n" +
            "    float2 outside = max(q, float2(0.0));\n" +
            "    float sd = length(outside) + min(max(q.x, q.y), 0.0) - radius;\n" +
            "    float rim = (1.0 - smoothstep(strokeWidth, strokeWidth + blurRadius, -sd))\n" +
            "        * (1.0 - smoothstep(-0.5, 0.5, sd));\n" +
            "    if (rim <= 0.0) return half4(0.0);\n" +
            "    float2 normal = sign(centered) * outside / max(length(outside), 0.0001);\n" +
            "    half light = half(abs(dot(normal, direction)) * rim * alpha);\n" +
            "    return half4(light, light, light, light);\n" +
            "}\n"
}
