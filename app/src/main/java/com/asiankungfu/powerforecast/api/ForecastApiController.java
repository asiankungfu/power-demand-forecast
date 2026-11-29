package com.asiankungfu.powerforecast.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** だれでも使える参照用 API。 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "forecast", description = "予測と実績の参照")
public class ForecastApiController {

    static final int MAX_ACCURACY_DAYS = 90;

    private final ForecastQueryService query;
    private final Clock clock;

    public ForecastApiController(ForecastQueryService query, Clock clock) {
        this.query = query;
        this.clock = clock;
    }

    @GetMapping("/forecasts/{date}")
    @Operation(summary = "指定日の48コマ分の予測・実績・東京電力の予測・ベースラインを返す（単位：万kW）")
    public ForecastQueryService.DayView forecast(
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return query.day(date);
    }

    @GetMapping("/accuracy")
    @Operation(summary = "直近の誤差（MAPE）を、本モデル・ベースライン・東京電力の予測で比べる")
    public ForecastQueryService.AccuracyView accuracy(@RequestParam(defaultValue = "7") int days) {
        if (days < 1 || days > MAX_ACCURACY_DAYS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "days は1〜" + MAX_ACCURACY_DAYS + "で指定してください");
        }
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        return query.accuracy(yesterday.minusDays(days - 1L), yesterday);
    }
}
