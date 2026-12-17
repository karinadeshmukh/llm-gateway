package com.llmgateway.gateway.cache;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Fast, deterministic 384-dimensional local embedder using word unigrams + character trigrams
 * with signed feature hashing and L2 normalization. Zero external dependencies.
 */
@Component
public class LocalHashEmbedder {

    public static final int DIMENSIONS = 384;

    public float[] embed(String text) {
        float[] vec = new float[DIMENSIONS];
        if (text == null || text.isBlank()) {
            vec[0] = 1.0f;
            return vec;
        }
        String normalized = text.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .trim()
                .replaceAll("\\s+", " ");
        String[] words = normalized.split(" ");
        for (String w : words) {
            if (!w.isEmpty()) {
                addFeature(vec, "w:" + w, 2.0f);
                if (w.length() >= 3) {
                    for (int i = 0; i <= w.length() - 3; i++) {
                        addFeature(vec, "c:" + w.substring(i, i + 3), 1.0f);
                    }
                }
            }
        }
        normalize(vec);
        return vec;
    }

    private void addFeature(float[] vec, String feature, float weight) {
        int h = feature.hashCode();
        int idx = Math.floorMod(h, DIMENSIONS);
        float sign = ((h >>> 31) == 0) ? 1.0f : -1.0f;
        vec[idx] += sign * weight;
    }

    private void normalize(float[] vec) {
        double sumSq = 0.0;
        for (float v : vec) {
            sumSq += (double) v * v;
        }
        if (sumSq == 0.0) {
            vec[0] = 1.0f;
            return;
        }
        float invNorm = (float) (1.0 / Math.sqrt(sumSq));
        for (int i = 0; i < vec.length; i++) {
            vec[i] *= invNorm;
        }
    }

    public static String toPgVectorLiteral(float[] vec) {
        StringBuilder sb = new StringBuilder(vec.length * 8);
        sb.append('[');
        for (int i = 0; i < vec.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(vec[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}
