package com.asiankungfu.powerforecast.api;

import com.asiankungfu.powerforecast.domain.Series;
import com.asiankungfu.powerforecast.forecast.LinearModel;
import com.asiankungfu.powerforecast.forecast.ModelProvider;
import com.asiankungfu.powerforecast.persistence.JobRunRepository;
import com.asiankungfu.powerforecast.persistence.ObservationRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 運用状態の公開情報（データがいつまであるか、直近のジョブ結果）。秘密情報は含めない。 */
@RestController
@RequestMapping("/api/v1")
@Tag(name = "status", description = "運用状態")
public class StatusController {

    private final ObservationRepository observations;
    private final JobRunRepository jobs;
    private final ModelProvider models;

    public StatusController(ObservationRepository observations, JobRunRepository jobs, ModelProvider models) {
        this.observations = observations;
        this.jobs = jobs;
        this.models = models;
    }

    @GetMapping("/status")
    @Operation(summary = "最新データの日付・使用中のモデル・直近のジョブ結果")
    public Status status() {
        return new Status(
                observations.latestDate(Series.TEPCO_ACTUAL).orElse(null),
                observations.latestDate(Series.MODEL_FORECAST).orElse(null),
                models.current().map(LinearModel::label).orElse("baseline only (model.json not found)"),
                jobs.recent(5).stream()
                        .map(j -> new JobView(j.jobName(), j.startedAt().toString(),
                                j.finishedAt() == null ? null : j.finishedAt().toString(), j.status()))
                        .toList());
    }

    public record Status(LocalDate latestActualDate, LocalDate latestForecastDate, String model, List<JobView> recentJobs) {
    }

    public record JobView(String job, String startedAt, String finishedAt, String status) {
    }
}
