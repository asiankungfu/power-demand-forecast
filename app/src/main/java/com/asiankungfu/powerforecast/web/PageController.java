package com.asiankungfu.powerforecast.web;

import com.asiankungfu.powerforecast.api.ForecastQueryService;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** 画面。グラフは画面側の JavaScript が /api/v1/forecasts/{date} を読んで描く。 */
@Controller
public class PageController {

    private final ForecastQueryService query;
    private final Clock clock;

    public PageController(ForecastQueryService query, Clock clock) {
        this.query = query;
        this.clock = clock;
    }

    @GetMapping("/")
    public String index(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                        Model model) {
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        LocalDate target = date == null ? tomorrow : date;
        LocalDate yesterday = LocalDate.now(clock).minusDays(1);
        model.addAttribute("date", target);
        model.addAttribute("prevDate", target.minusDays(1));
        model.addAttribute("nextDate", target.plusDays(1));
        model.addAttribute("day", query.day(target));
        model.addAttribute("recent", query.accuracy(yesterday.minusDays(6), yesterday));
        return "index";
    }

    @GetMapping("/about")
    public String about() {
        return "about";
    }
}
