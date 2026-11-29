package com.asiankungfu.powerforecast.persistence;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class HolidayRepository {

    private final JdbcTemplate jdbc;

    public HolidayRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public int replaceAll(Map<LocalDate, String> holidays) {
        if (holidays.isEmpty()) {
            return 0; // 取得に失敗して空のときに、既存の祝日を消さない
        }
        jdbc.update("DELETE FROM holiday");
        List<Object[]> args = holidays.entrySet().stream()
                .map(e -> new Object[] {Date.valueOf(e.getKey()), e.getValue()})
                .toList();
        jdbc.batchUpdate("INSERT INTO holiday (day, name) VALUES (?, ?)", args);
        return args.size();
    }

    public boolean isHoliday(LocalDate date) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM holiday WHERE day = ?", Integer.class, Date.valueOf(date));
        return n != null && n > 0;
    }

    public int count() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM holiday", Integer.class);
        return n == null ? 0 : n;
    }
}
