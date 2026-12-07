package com.cinegrade.camera.gl

object CinemaShaders {

    const val VERTEX_SHADER = """
        attribute vec4 aPosition;
        attribute vec2 aTexCoord;

        uniform mat4 uTexMatrix;
        uniform vec2 uAspectScale;
        uniform vec2 uStabilizeShift;
        uniform float uStabilizeZoom;
        uniform float uStabilizeCos;
        uniform float uStabilizeSin;

        varying vec2 vTexCoord;
        varying vec2 vScreenUv;

        void main() {
            vec2 rotated = vec2(
                aPosition.x * uStabilizeCos - aPosition.y * uStabilizeSin,
                aPosition.x * uStabilizeSin + aPosition.y * uStabilizeCos
            );
            vec2 stabilized = rotated * uStabilizeZoom + uStabilizeShift;
            vec4 scaledPos = vec4(stabilized.x * uAspectScale.x, stabilized.y * uAspectScale.y, 0.0, 1.0);
            gl_Position = scaledPos;
            vec4 transformed = uTexMatrix * vec4(aTexCoord, 0.0, 1.0);
            vTexCoord = transformed.xy;
            vScreenUv = vec2(aPosition.x * 0.5 + 0.5, aPosition.y * 0.5 + 0.5);
        }
    """

    const val FRAGMENT_SHADER = """
        #extension GL_OES_EGL_image_external : require
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif

        uniform samplerExternalOES sTexture;
        uniform sampler2D sLutTexture;
        varying vec2 vTexCoord;
        varying vec2 vScreenUv;

        uniform vec3 uExpGainRgb;
        uniform float uContrast;
        uniform float uShadows;
        uniform float uHighlights;
        uniform float uSaturation;
        uniform float uVibrance;
        uniform float uFilmFade;
        uniform float uSharpness;
        uniform float uSkyFoliagePop;
        uniform vec3 uShadowTint;
        uniform vec3 uMidTint;
        uniform vec3 uHighlightTint;
        uniform float uMonochrome;
        uniform float uIntensity;
        uniform float uHasLut;
        uniform float uLutSize;
        uniform vec2 uTexelSize;

        float luma709(vec3 c) {
            return dot(c, vec3(0.2126, 0.7152, 0.0722));
        }

        vec3 sampleCubeLut(vec3 color, float size) {
            float maxIdx = size - 1.0;
            float bluePos = clamp(color.b, 0.0, 1.0) * maxIdx;
            float slice0 = floor(bluePos);
            float slice1 = min(slice0 + 1.0, maxIdx);
            float fracB = bluePos - slice0;
            float texW = size * size;

            float rCoord = clamp(color.r, 0.0, 1.0) * maxIdx + 0.5;
            float gCoord = (clamp(color.g, 0.0, 1.0) * maxIdx + 0.5) / size;

            vec2 uv0 = vec2((slice0 * size + rCoord) / texW, gCoord);
            vec2 uv1 = vec2((slice1 * size + rCoord) / texW, gCoord);

            vec3 c0 = texture2D(sLutTexture, uv0).rgb;
            vec3 c1 = texture2D(sLutTexture, uv1).rgb;
            return mix(c0, c1, fracB);
        }

        vec3 filmicRollOff(vec3 x, float strength) {
            vec3 c = max(x, vec3(0.0));
            vec3 over = max(c - vec3(0.65), vec3(0.0));
            float s = clamp(strength, 0.3, 1.8);
            vec3 comp = over / (vec3(1.0) + over * s);
            vec3 rolled = vec3(0.65) + min(comp / (vec3(1.0) + comp * 0.25), vec3(0.35));
            return clamp(mix(c, rolled, step(vec3(0.65), c)), 0.0, 1.0);
        }

        vec3 smoothContrast(vec3 x, float contrast) {
            vec3 scaled = clamp(vec3(0.48) + (x - vec3(0.48)) * contrast, 0.0, 1.0);
            vec3 s = scaled * scaled * (3.0 - 2.0 * scaled);
            float blend = clamp((contrast - 1.0) * 0.35, 0.0, 0.25);
            return clamp(mix(scaled, s, blend), 0.0, 1.0);
        }

        vec3 applyColorGrade(vec3 origSrgb) {
            if (uHasLut > 0.5) {
                vec3 lutColor = sampleCubeLut(origSrgb, uLutSize);
                return clamp(mix(origSrgb, lutColor, uIntensity), 0.0, 1.0);
            }

            // 1. Fast gamma <-> linear approximation (sqrt/square is ~4x faster on Adreno GPUs than pow)
            vec3 origLin = origSrgb * origSrgb;
            vec3 c = origLin * uExpGainRgb;

            // 2. Filmic highlight roll-off (whites stay white, never muddy gray)
            float hStrength = 0.7 - uHighlights * 1.4;
            c = filmicRollOff(c, hStrength);

            // 3. Anchored shadow recovery (lifts dark midtones while keeping deep blacks rich)
            float linLuma = clamp(luma709(c), 0.0, 1.0);
            float anchor = linLuma / (linLuma + 0.035);
            float shadowBand = anchor * (1.0 - linLuma) * (1.0 - linLuma) * 1.6;
            float gain = clamp(1.0 + uShadows * shadowBand, 0.6, 1.8);
            c = clamp(c * gain, 0.0, 1.0);

            // Convert to perceptual domain
            vec3 p = sqrt(c);
            vec3 origP = origSrgb;

            // 4. Clean contrast curve
            p = smoothContrast(p, uContrast);

            // 5. Monochrome OR skin-safe vibrance + subtle rich color density
            float pLuma = luma709(p);
            if (uMonochrome > 0.5) {
                p = vec3(pLuma);
            } else {
                float maxC = max(p.r, max(p.g, p.b));
                float minC = min(p.r, min(p.g, p.b));
                float curSat = maxC - minC;

                float rg = p.r - p.g;
                float gb = p.g - p.b;
                float skinMask = 0.0;
                if (rg > 0.0 && gb > 0.0) {
                    skinMask = clamp(min(rg * 5.0, gb * 6.0) * (1.0 - max(0.0, rg - 0.26) * 3.0), 0.0, 1.0);
                }

                float coolGreenWeight = clamp(max(p.b - p.r, p.g - p.r) * 1.6, 0.0, 1.0);
                float vibFactor = 1.0 + uVibrance * (1.0 - curSat) * (1.0 - curSat) * (1.0 - 0.75 * skinMask);
                float satFactor = clamp((uSaturation + uSkyFoliagePop * coolGreenWeight * 0.5) * vibFactor, 0.0, 1.38);
                float densityLuma = clamp(pLuma - uSkyFoliagePop * coolGreenWeight * 0.025, 0.0, 1.0);

                p = clamp(vec3(densityLuma) + (p - vec3(pLuma)) * satFactor, 0.0, 1.0);
            }

            // 6. Subtle 3-way color harmony
            float sW = (1.0 - pLuma) * (1.0 - pLuma);
            float hW = pLuma * pLuma;
            float mW = clamp(4.0 * pLuma * (1.0 - pLuma), 0.0, 1.0);
            p = clamp(p + uShadowTint * sW + uMidTint * mW + uHighlightTint * hW, 0.0, 1.0);

            // 7. Subtle print fade
            if (uFilmFade > 0.0) {
                p = vec3(uFilmFade) + p * (1.0 - uFilmFade);
            }

            // Blend with original (already in perceptual domain)
            return clamp(mix(origP, p, uIntensity), 0.0, 1.0);
        }

        void main() {
            vec3 orig = texture2D(sTexture, vTexCoord).rgb;
            vec3 graded = applyColorGrade(orig);
            gl_FragColor = vec4(graded, 1.0);
        }
    """
}
