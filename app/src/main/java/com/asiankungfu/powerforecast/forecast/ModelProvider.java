package com.asiankungfu.powerforecast.forecast;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * classpath:model/model.json を読み込む。ファイルが無い・壊れているときは
 * モデル無しとして扱い、予測はベースライン（1週間前の同じコマ）で代用する。
 * 「モデルが無いのに有るふりをしない」ため、どちらで出したかは必ず記録する。
 */
@Component
public class ModelProvider {

    private static final Logger log = LoggerFactory.getLogger(ModelProvider.class);

    private final Optional<LinearModel> model;

    @Autowired
    public ModelProvider(ObjectMapper mapper) {
        this(mapper, new ClassPathResource("model/model.json"));
    }

    ModelProvider(ObjectMapper mapper, Resource resource) {
        this.model = load(mapper, resource);
    }

    public Optional<LinearModel> current() {
        return model;
    }

    static Optional<LinearModel> load(ObjectMapper mapper, Resource resource) {
        if (!resource.exists()) {
            log.warn("モデルファイルがありません。ベースラインで予測します: {}", resource);
            return Optional.empty();
        }
        try (InputStream in = resource.getInputStream()) {
            LinearModel m = fromJson(mapper, mapper.readTree(in));
            log.info("モデルを読み込みました: {}", m.label());
            return Optional.of(m);
        } catch (IOException | IllegalArgumentException e) {
            log.error("モデルを読み込めません。ベースラインで予測します", e);
            return Optional.empty();
        }
    }

    @SuppressWarnings("unchecked")
    public static LinearModel fromJson(ObjectMapper mapper, JsonNode node) {
        List<String> names = new ArrayList<>();
        node.path("featureNames").forEach(n -> names.add(n.asText()));
        JsonNode coefNode = node.path("coefficients");
        double[] coef = new double[coefNode.size()];
        for (int i = 0; i < coef.length; i++) {
            coef[i] = coefNode.get(i).asDouble();
        }
        Map<String, Object> meta = mapper.convertValue(node.path("metadata"), Map.class);
        return new LinearModel(node.path("featureSpecVersion").asInt(), names, coef,
                node.path("intercept").asDouble(), meta);
    }
}
