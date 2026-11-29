package com.asiankungfu.powerforecast.forecast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Python（学習側）と Java（推論側）で、同じ入力から同じ特徴量・同じ予測値になることを確かめる。
 * 照合データ parity/vectors.json は Python の `forecast_ml.cli export` が作る。
 */
class FeatureBuilderParityTest {

    private static JsonNode vectors;
    private static LinearModel model;

    @BeforeAll
    static void load() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = FeatureBuilderParityTest.class.getResourceAsStream("/parity/vectors.json")) {
            assertThat(in).as("parity/vectors.json が必要です（ml/ で export を実行）").isNotNull();
            vectors = mapper.readTree(in);
        }
        model = ModelProvider.fromJson(mapper, vectors.path("model"));
    }

    @Test
    void featureNamesMatchPython() {
        List<String> pythonNames = new ArrayList<>();
        vectors.path("model").path("featureNames").forEach(n -> pythonNames.add(n.asText()));
        assertThat(FeatureBuilder.FEATURE_NAMES).containsExactlyElementsOf(pythonNames);
    }

    @Test
    void featuresAndPredictionsMatchPython() {
        assertThat(vectors.path("cases").size()).isGreaterThan(10);
        for (JsonNode c : vectors.path("cases")) {
            double[] x = FeatureBuilder.build(new FeatureBuilder.Inputs(
                    LocalDate.parse(c.path("date").asText()), c.path("slot").asInt(),
                    c.path("lag2").asDouble(), c.path("lag7").asDouble(),
                    c.path("tempC").asDouble(), c.path("holiday").asBoolean()));
            JsonNode expected = c.path("expectedFeatures");
            assertThat(x).hasSize(expected.size());
            for (int i = 0; i < x.length; i++) {
                assertThat(x[i]).as("%s %s feature[%d]=%s", c.path("date").asText(), c.path("slot").asInt(),
                        i, FeatureBuilder.FEATURE_NAMES.get(i)).isCloseTo(expected.get(i).asDouble(), within(1e-9));
            }
            double want = c.path("expectedPrediction").asDouble();
            assertThat(model.predict(x)).isCloseTo(want, within(Math.abs(want) * 1e-9 + 1e-6));
        }
    }

    @Test
    void mondaySlotOneIsTheAllZeroBaseline() {
        double[] x = FeatureBuilder.build(new FeatureBuilder.Inputs(LocalDate.of(2026, 1, 5), 1, 0, 0, 20.0, false));
        for (int i = 0; i < x.length; i++) {
            assertThat(x[i]).as(FeatureBuilder.FEATURE_NAMES.get(i)).isZero();
        }
    }

    @Test
    void yearEnd() {
        assertThat(FeatureBuilder.isYearEnd(LocalDate.of(2026, 12, 28))).isFalse();
        assertThat(FeatureBuilder.isYearEnd(LocalDate.of(2026, 12, 29))).isTrue();
        assertThat(FeatureBuilder.isYearEnd(LocalDate.of(2027, 1, 3))).isTrue();
        assertThat(FeatureBuilder.isYearEnd(LocalDate.of(2027, 1, 4))).isFalse();
    }

    @Test
    void modelWithDifferentFeatureOrderIsRejected() {
        List<String> shuffled = new ArrayList<>(FeatureBuilder.FEATURE_NAMES);
        java.util.Collections.swap(shuffled, 0, 1);
        assertThatThrownBy(() -> new LinearModel(FeatureBuilder.FEATURE_SPEC_VERSION, shuffled,
                new double[shuffled.size()], 0, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
