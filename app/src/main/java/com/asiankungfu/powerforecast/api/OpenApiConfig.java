package com.asiankungfu.powerforecast.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** /swagger-ui.html に出る API 仕様書の基本情報。 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("電力需要予測 API").version("v1")
                        .description("東京エリアの翌日の電力需要（30分ごと）の予測。"
                                + "出典：東京電力パワーグリッド「でんき予報」、Open-Meteo.com（CC BY 4.0）、内閣府「国民の祝日」。"))
                .components(new Components().addSecuritySchemes("apiKey",
                        new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                                .in(SecurityScheme.In.HEADER).name("X-API-Key")));
    }
}
