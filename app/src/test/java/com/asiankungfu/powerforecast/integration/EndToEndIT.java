package com.asiankungfu.powerforecast.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.asiankungfu.powerforecast.source.HttpFetcher;
import com.asiankungfu.powerforecast.support.Fixtures;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.nio.charset.Charset;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * 本物の PostgreSQL（Docker）を立てて、取り込み → 予測 → 参照 → 操作ログ までを通しで確かめる。
 * 外部サイトへの通信だけは偽物（HttpFetcher のモック）に置き換える。
 */
@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.security.admin-key-sha256=944650a7cd0f9e14d5c4fb15edbffb7fa45fb9ed36a4fa9be3d7e5476ae51bd9")
class EndToEndIT {

    private static final String KEY = "test-admin-key";
    private static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @TestConfiguration
    static class FixedClock {
        /** 「今日」を 2026-11-30 13:00 に固定する。 */
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(ZonedDateTime.of(2026, 11, 30, 13, 0, 0, 0, JST).toInstant(), JST);
        }
    }

    @MockitoBean
    HttpFetcher fetcher;

    @Autowired
    TestRestTemplate rest;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void fakeExternalSites() {
        when(fetcher.get(any())).thenAnswer(inv -> {
            String uri = inv.getArgument(0, URI.class).toString();
            if (uri.contains("AREA_202611.zip")) {
                return Optional.of(Fixtures.monthZip(LocalDate.of(2026, 11, 1), 30));
            }
            if (uri.contains("open-meteo")) {
                return Optional.of(Fixtures.openMeteoJson(LocalDate.of(2026, 11, 20), LocalDate.of(2026, 12, 2)).getBytes());
            }
            if (uri.contains("syukujitsu")) {
                return Optional.of("月日,名称\n2026/11/23,勤労感謝の日\n".getBytes(Charset.forName("windows-31j")));
            }
            return Optional.empty();
        });
    }

    private HttpHeaders adminHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.set("X-API-Key", KEY);
        h.set("X-Request-Id", "it-test-1");
        return h;
    }

    @Test
    void dailyJobIngestsForecastsAndIsAudited() {
        ResponseEntity<String> unauthorized = rest.postForEntity("/api/v1/admin/jobs/daily", null, String.class);
        assertThat(unauthorized.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        ResponseEntity<JsonNode> daily = rest.exchange("/api/v1/admin/jobs/daily", HttpMethod.POST,
                new HttpEntity<>(adminHeaders()), JsonNode.class);
        assertThat(daily.getStatusCode()).isEqualTo(HttpStatus.OK);
        // 明日 = 12/1。D-2 = 11/29 と D-7 = 11/24 の実績はある。model.json が無いのでベースラインで代用される。
        JsonNode forecast = daily.getBody().path("forecast");
        assertThat(forecast.path("target").asText()).isEqualTo("2026-12-01");
        assertThat(forecast.path("modelSlots").asInt() + forecast.path("fallbackSlots").asInt()).isEqualTo(48);

        ResponseEntity<JsonNode> day = rest.getForEntity("/api/v1/forecasts/2026-12-01", JsonNode.class);
        assertThat(day.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode slot1 = day.getBody().path("slots").get(0);
        // 1週間前（11/24）のコマ1の値を 万kW に直したもの
        double expected = Math.round(Fixtures.demand(LocalDate.of(2026, 11, 24), 1) * 2 / 10_000.0 * 10) / 10.0;
        assertThat(slot1.path("baselineLag7").asDouble()).isEqualTo(expected);

        Integer audits = jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'job.daily' AND outcome = 'SUCCESS' AND request_id = 'it-test-1'",
                Integer.class);
        assertThat(audits).isEqualTo(1);
        Integer jobs = jdbc.queryForObject("SELECT COUNT(*) FROM job_run WHERE job_name = 'daily' AND status = 'SUCCEEDED'",
                Integer.class);
        assertThat(jobs).isEqualTo(1);
        Integer holidays = jdbc.queryForObject("SELECT COUNT(*) FROM holiday", Integer.class);
        assertThat(holidays).isEqualTo(1);

        // 13:00 は締め（14:00）前なので「今日=11/30 の予測」を求める → 無いので DOWN（予測の鮮度チェックが働く）
        ResponseEntity<JsonNode> health = rest.getForEntity("/actuator/health", JsonNode.class);
        assertThat(health.getBody().path("components").path("forecastFreshness").path("status").asText())
                .isEqualTo("DOWN");
        ResponseEntity<JsonNode> liveness = rest.getForEntity("/actuator/health/liveness", JsonNode.class);
        assertThat(liveness.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void uploadedTepcoZipIsStoredLikeFetchedOne() {
        // 東京電力は海外からの ZIP の取得を拒否するので、日本の回線で取った ZIP を送って取り込む
        byte[] zip = Fixtures.monthZip(LocalDate.of(2026, 12, 1), 3);
        HttpHeaders h = adminHeaders();
        h.setContentType(MediaType.parseMediaType("application/zip"));
        ResponseEntity<JsonNode> res = rest.exchange("/api/v1/admin/jobs/import-tepco-zip", HttpMethod.POST,
                new HttpEntity<>(zip, h), JsonNode.class);
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(res.getBody().path("from").asText()).isEqualTo("2026-12-01");
        assertThat(res.getBody().path("to").asText()).isEqualTo("2026-12-03");

        Integer actual = jdbc.queryForObject(
                "SELECT COUNT(*) FROM observation WHERE series = 'tepco_actual' AND target_date = DATE '2026-12-03'",
                Integer.class);
        assertThat(actual).isEqualTo(48);
        Integer jobs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM job_run WHERE job_name = 'import-tepco-zip' AND status = 'SUCCEEDED'", Integer.class);
        assertThat(jobs).isEqualTo(1);

        // ZIP でないものは 400 で断る
        ResponseEntity<String> bad = rest.exchange("/api/v1/admin/jobs/import-tepco-zip", HttpMethod.POST,
                new HttpEntity<>("not a zip".getBytes(), h), String.class);
        assertThat(bad.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void indexPageRenders() {
        ResponseEntity<String> page = rest.getForEntity("/?date=2026-12-01", String.class);
        assertThat(page.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(page.getBody()).contains("電力需要予測", "でんき予報", "Open-Meteo");
    }
}
