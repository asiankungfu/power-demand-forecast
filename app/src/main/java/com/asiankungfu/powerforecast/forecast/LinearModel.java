package com.asiankungfu.powerforecast.forecast;

import java.util.List;
import java.util.Map;

/**
 * Python で学習した線形モデル（標準化は係数に畳み込み済み）。
 * 予測値 = intercept + Σ coefficients[i] * x[i]
 */
public record LinearModel(int featureSpecVersion, List<String> featureNames, double[] coefficients,
                          double intercept, Map<String, Object> metadata) {

    public LinearModel {
        if (featureSpecVersion != FeatureBuilder.FEATURE_SPEC_VERSION) {
            throw new IllegalArgumentException("特徴量の仕様バージョンが一致しません: model=" + featureSpecVersion
                    + " app=" + FeatureBuilder.FEATURE_SPEC_VERSION);
        }
        if (!FeatureBuilder.FEATURE_NAMES.equals(featureNames)) {
            throw new IllegalArgumentException("特徴量の名前・並び順が Java 側と一致しません");
        }
        if (coefficients.length != featureNames.size()) {
            throw new IllegalArgumentException("係数の数が特徴量の数と一致しません");
        }
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public double predict(double[] x) {
        if (x.length != coefficients.length) {
            throw new IllegalArgumentException("特徴量の数が違います: " + x.length);
        }
        double y = intercept;
        for (int i = 0; i < x.length; i++) {
            y += coefficients[i] * x[i];
        }
        return y;
    }

    /** 画面や API に出す短い説明（例: "Ridge 2022-04-08..2026-11-28"）。 */
    public String label() {
        Object trainedOn = metadata.getOrDefault("trainedOn", "?");
        return "Ridge " + trainedOn;
    }
}
