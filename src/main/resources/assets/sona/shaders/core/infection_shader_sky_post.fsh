#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform vec4 ColorModulator;
uniform mat4 InverseProjection;
uniform mat4 InverseViewRotation;
uniform vec3 CameraPosition;
uniform vec3 InfectionColor;
uniform vec3 InfectionSkyColor;
uniform float InfectionWeight;
uniform float SeaLevel;
uniform float Time;

in vec2 texCoord0;
in vec4 vertexColor;

out vec4 fragColor;

float luminance(vec3 color) {
    return dot(color, vec3(0.2126, 0.7152, 0.0722));
}

float sceneBrightness() {
    ivec2 size = textureSize(SceneColor, 0);
    int lastLevel = int(floor(log2(float(max(size.x, size.y)))));
    return luminance(texelFetch(SceneColor, ivec2(0), lastLevel).rgb);
}

vec3 compressBrightness(vec3 color, float daylight) {
    float luma = luminance(color);
    float excess = max(luma - 0.22, 0.0);
    float response = smoothstep(0.22, 0.42, luma);
    float reduction = 0.38 * InfectionWeight * daylight * excess * response;
    return color * (1.0 - reduction / max(luma, 0.0001));
}

float hash3(vec3 p) {
    return fract(sin(dot(p, vec3(127.1, 311.7, 74.7))) * 43758.5453);
}

float infectionNoise(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = mix(hash3(i), hash3(i + vec3(1.0, 0.0, 0.0)), f.x);
    float b = mix(hash3(i + vec3(0.0, 1.0, 0.0)), hash3(i + vec3(1.0, 1.0, 0.0)), f.x);
    float c = mix(hash3(i + vec3(0.0, 0.0, 1.0)), hash3(i + vec3(1.0, 0.0, 1.0)), f.x);
    float d = mix(hash3(i + vec3(0.0, 1.0, 1.0)), hash3(i + vec3(1.0, 1.0, 1.0)), f.x);
    return mix(mix(a, b, f.y), mix(c, d, f.y), f.z);
}

void main() {
    ivec2 sceneSize = textureSize(SceneColor, 0);
    ivec2 scenePixel = clamp(ivec2(texCoord0 * vec2(sceneSize)), ivec2(0), sceneSize - 1);
    vec4 scene = texelFetch(SceneColor, scenePixel, 0) * vertexColor * ColorModulator;
    float ambientBrightness = sceneBrightness();
    float daylight = smoothstep(0.26, 0.50, ambientBrightness);
    scene.rgb = compressBrightness(scene.rgb, daylight);
    float depth = texture(SceneDepth, texCoord0).r;
    bool isSky = depth >= 0.999999;
    if (isSky) {
        float skyLuma = luminance(scene.rgb);
        float tintLuma = luminance(InfectionSkyColor);
        vec3 skyTint = InfectionSkyColor * (skyLuma / max(tintLuma, 0.001));
        float skyStrength = 0.85 * InfectionWeight * smoothstep(0.001, 0.03, tintLuma);
        scene.rgb = mix(scene.rgb, clamp(skyTint, 0.0, 1.0), skyStrength);
    }

    float projectedDepth = isSky ? 1.0 : depth * 2.0 - 1.0;
    vec4 viewPosition = InverseProjection * vec4(texCoord0 * 2.0 - 1.0, projectedDepth, 1.0);
    viewPosition /= viewPosition.w;
    vec3 worldOffset = (InverseViewRotation * vec4(viewPosition.xyz, 0.0)).xyz;
    float distanceToSurface = length(worldOffset);
    float rayLength = isSky ? 160.0 : min(max(distanceToSurface - 12.0, 0.0), 160.0);
    if (rayLength <= 0.0) {
        fragColor = scene;
        return;
    }

    vec3 direction = worldOffset / max(distanceToSurface, 0.0001);
    float sceneLuma = luminance(scene.rgb);
    vec3 fogHue = mix(InfectionSkyColor, InfectionColor, smoothstep(0.001, 0.03, luminance(InfectionColor)));
    float tintLuma = max(luminance(fogHue), 0.001);
    float targetLuma = mix(sceneLuma, ambientBrightness * 0.82, daylight);
    vec3 fogTint = clamp(fogHue * (targetLuma / tintLuma), 0.0, 1.0);
    fogTint = mix(scene.rgb, fogTint, smoothstep(0.001, 0.03, tintLuma));

    float stepLength = rayLength / 8.0;
    float transmittance = 1.0;
    vec3 scattering = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        float rayDistance = 12.0 + stepLength * (float(i) + 0.5);
        vec3 samplePosition = CameraPosition + direction * rayDistance;
        float heightDensity = exp(-max(samplePosition.y - SeaLevel - 20.0, 0.0) * 0.012);
        vec3 noisePosition = samplePosition * vec3(0.018, 0.030, 0.018);
        noisePosition.xz += vec2(Time * 0.00035, Time * 0.00020);
        float cloud = infectionNoise(noisePosition);
        float density = InfectionWeight * 0.009 * heightDensity * mix(0.35, 1.65, cloud);
        float segmentTransmittance = exp(-density * stepLength);
        vec3 scatteringColor = fogTint * mix(1.0, mix(0.88, 1.12, cloud), daylight);
        scattering += transmittance * (1.0 - segmentTransmittance) * scatteringColor;
        transmittance *= segmentTransmittance;
    }

    float fogAmount = 1.0 - transmittance;
    float farDistance = isSky ? 172.0 : distanceToSurface;
    float farProtection = mix(1.0, 0.45, smoothstep(92.0, 172.0, farDistance));
    float boundedAmount = min(fogAmount, 0.65) * farProtection;
    vec3 averageScattering = scattering / max(fogAmount, 0.0001);
    fragColor = vec4(mix(scene.rgb, averageScattering, boundedAmount), scene.a);
}
