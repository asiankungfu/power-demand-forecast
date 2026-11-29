package com.asiankungfu.powerforecast.config;

import java.time.Clock;
import java.time.ZoneId;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 「今日」「明日」の判断はすべて日本時間で行う。
 * Clock を Bean にしておくと、テストで時刻を固定できる。
 */
@Configuration
public class ClockConfig {

    public static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    @Bean
    public Clock clock() {
        return Clock.system(JST);
    }
}
