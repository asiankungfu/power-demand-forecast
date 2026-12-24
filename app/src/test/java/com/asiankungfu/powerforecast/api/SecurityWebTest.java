package com.asiankungfu.powerforecast.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.asiankungfu.powerforecast.config.AppProperties;
import com.asiankungfu.powerforecast.config.ClockConfig;
import com.asiankungfu.powerforecast.forecast.ForecastService;
import com.asiankungfu.powerforecast.ingest.DailyJobService;
import com.asiankungfu.powerforecast.ingest.IngestionService;
import com.asiankungfu.powerforecast.persistence.AuditLogRepository;
import com.asiankungfu.powerforecast.security.SecurityConfig;
import com.asiankungfu.powerforecast.source.SourceException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 認可のルールを確かめる：参照用 API はだれでも、管理用 API は正しい API キーがある時だけ。
 */
@WebMvcTest(controllers = {AdminJobController.class, ForecastApiController.class})
@Import({SecurityConfig.class, ClockConfig.class})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = "app.security.admin-key-sha256=" + SecurityWebTest.KEY_SHA256)
class SecurityWebTest {

    static final String KEY = "test-admin-key";
    /** echo -n test-admin-key | sha256sum */
    static final String KEY_SHA256 = "944650a7cd0f9e14d5c4fb15edbffb7fa45fb9ed36a4fa9be3d7e5476ae51bd9";

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DailyJobService jobs;
    @MockitoBean
    AuditLogRepository auditLogs;
    @MockitoBean
    ForecastQueryService query;

    @Test
    void publicForecastApiNeedsNoKey() throws Exception {
        when(query.day(any())).thenReturn(new ForecastQueryService.DayView(LocalDate.of(2026, 12, 1), "万kW",
                null, List.of(), new ForecastQueryService.AccuracyView(null, null, null, null, null)));
        mvc.perform(get("/api/v1/forecasts/2026-12-01"))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(header().exists("Content-Security-Policy"));
    }

    @Test
    void invalidDateIsBadRequest() throws Exception {
        mvc.perform(get("/api/v1/forecasts/not-a-date")).andExpect(status().isBadRequest());
    }

    @Test
    void adminApiWithoutKeyIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/admin/jobs/daily")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminApiWithWrongKeyIsUnauthorized() throws Exception {
        mvc.perform(post("/api/v1/admin/jobs/daily").header("X-API-Key", "wrong"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void adminApiWithCorrectKeyRuns() throws Exception {
        when(jobs.runForecast(LocalDate.of(2026, 12, 2)))
                .thenReturn(new ForecastService.Result(LocalDate.of(2026, 12, 2), 48, 0, 0, "Ridge test"));
        mvc.perform(post("/api/v1/admin/jobs/forecast").param("date", "2026-12-02").header("X-API-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.modelSlots").value(48));
    }

    @Test
    void zipImportNeedsKey() throws Exception {
        mvc.perform(post("/api/v1/admin/jobs/import-tepco-zip").contentType("application/zip").content(new byte[] {1}))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void zipImportWithKeyRuns() throws Exception {
        when(jobs.runImportTepcoZip(any())).thenReturn(
                new IngestionService.ZipImport(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 23), 2208));
        mvc.perform(post("/api/v1/admin/jobs/import-tepco-zip").header("X-API-Key", KEY)
                        .contentType("application/zip").content(new byte[] {1, 2, 3}))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.to").value("2026-12-23"))
                .andExpect(jsonPath("$.saved").value(2208));
    }

    @Test
    void zipImportRejectsEmptyAndUnreadableBodies() throws Exception {
        mvc.perform(post("/api/v1/admin/jobs/import-tepco-zip").header("X-API-Key", KEY)
                        .contentType("application/zip").content(new byte[0]))
                .andExpect(status().isBadRequest());
        when(jobs.runImportTepcoZip(any())).thenThrow(new SourceException("壊れた ZIP"));
        mvc.perform(post("/api/v1/admin/jobs/import-tepco-zip").header("X-API-Key", KEY)
                        .contentType("application/zip").content(new byte[] {9}))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("東京電力の ZIP として読めませんでした"));
    }

    @Test
    void unknownPathsAreDenied() throws Exception {
        mvc.perform(get("/internal/secret")).andExpect(status().isUnauthorized());
    }

    @Test
    void keyHashConstantIsCorrect() {
        String actual = HexFormat.of().formatHex(
                com.asiankungfu.powerforecast.security.ApiKeyAuthenticationFilter.sha256(KEY));
        org.assertj.core.api.Assertions.assertThat(actual).isEqualTo(KEY_SHA256);
    }
}
