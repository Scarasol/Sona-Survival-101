#version 150

uniform sampler2D SceneColor;
uniform sampler2D SceneDepth;
uniform mat4 InverseProjection;
uniform mat4 InverseViewRotation;
uniform vec3 CameraPosition;
uniform vec3 FogColor;
uniform float FogWeight;
uniform float FogDistance;
uniform float SeaLevel;
uniform float Time;

in vec2 texCoord0;
out vec4 fragColor;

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
    vec4 scene = texture(SceneColor, texCoord0);
    float depth = texture(SceneDepth, texCoord0).r;
    bool isSky = depth >= 0.999999;
    float projectedDepth = isSky ? 1.0 : depth * 2.0 - 1.0;
    vec4 viewPosition = InverseProjection * vec4(texCoord0 * 2.0 - 1.0, projectedDepth, 1.0);
    viewPosition /= viewPosition.w;
    vec3 worldOffset = (InverseViewRotation * vec4(viewPosition.xyz, 0.0)).xyz;
    float distanceToSurface = length(worldOffset);
    float rayLength = isSky ? FogDistance : min(distanceToSurface, FogDistance);
    if (rayLength <= 0.0) {
        fragColor = scene;
        return;
    }

    vec3 direction = worldOffset / max(distanceToSurface, 0.0001);
    float stepLength = rayLength / 8.0;
    float transmittance = 1.0;
    vec3 scattering = vec3(0.0);
    for (int i = 0; i < 8; i++) {
        float rayDistance = stepLength * (float(i) + 0.5);
        vec3 samplePosition = CameraPosition + direction * rayDistance;
        float heightDensity = exp(-max(samplePosition.y - SeaLevel - 20.0, 0.0) * 0.012);
        vec3 noisePosition = samplePosition * vec3(0.018, 0.030, 0.018);
        noisePosition.xz += vec2(Time * 0.00035, Time * 0.00020);
        float cloud = infectionNoise(noisePosition);
        float density = FogWeight * 0.011 * heightDensity * mix(0.35, 1.65, cloud);
        float segmentTransmittance = exp(-density * stepLength);
        vec3 scatteringColor = FogColor * mix(0.80, 1.08, cloud);
        scattering += transmittance * (1.0 - segmentTransmittance) * scatteringColor;
        transmittance *= segmentTransmittance;
    }

    if (isSky) {
        float horizon = 1.0 - smoothstep(0.0, 0.25, abs(direction.y));
        float horizonStrength = smoothstep(0.05, 0.65, FogWeight) * horizon;
        scene.rgb = mix(scene.rgb, FogColor, 0.85 * horizonStrength);
    }
    fragColor = vec4(scene.rgb * transmittance + scattering, scene.a);
}
