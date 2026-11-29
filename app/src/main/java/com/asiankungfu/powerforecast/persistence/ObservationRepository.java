package com.asiankungfu.powerforecast.persistence;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * observation テーブルへのアクセス。SQL を自分で書くことで、
 * どんな問い合わせが DB に飛ぶかをコードから読めるようにしている。
 */
@Repository
public class ObservationRepository {

    private static final String UPSERT = """
            INSERT INTO observation (series, target_date, slot, value, method, updated_at)
            VALUES (?, ?, ?, ?, ?, now())
            ON CONFLICT (series, target_date, slot)
            DO UPDATE SET value = EXCLUDED.value, method = EXCLUDED.method, updated_at = now()
            """;

    private final JdbcTemplate jdbc;

    public ObservationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 同じ系列・日・コマがあれば上書きする（公表値の修正に追従するため）。 */
    @Transactional
    public int upsert(Collection<Observation> observations, String method) {
        List<Object[]> args = observations.stream()
                .map(o -> new Object[] {o.series().code(), Date.valueOf(o.date()), o.slot(), o.value(), method})
                .toList();
        int[][] counts = jdbc.batchUpdate(UPSERT, args, 500, (ps, a) -> {
            for (int i = 0; i < a.length; i++) {
                ps.setObject(i + 1, a[i]);
            }
        });
        int total = 0;
        for (int[] batch : counts) {
            total += batch.length;
        }
        return total;
    }

    /** 1日分を「コマ番号 → 値」の配列で返す。添字0は使わず、値の無いコマは null。 */
    public Double[] findDay(Series series, LocalDate date) {
        Double[] values = new Double[Observation.SLOTS_PER_DAY + 1];
        jdbc.query("SELECT slot, value FROM observation WHERE series = ? AND target_date = ?",
                rs -> {
                    values[rs.getInt("slot")] = rs.getDouble("value");
                },
                series.code(), Date.valueOf(date));
        return values;
    }

    /** 指定日の全系列をまとめて返す（画面と API 用）。 */
    public Map<Series, Double[]> findDayAllSeries(LocalDate date) {
        Map<Series, Double[]> result = new EnumMap<>(Series.class);
        for (Series s : Series.values()) {
            result.put(s, new Double[Observation.SLOTS_PER_DAY + 1]);
        }
        jdbc.query("SELECT series, slot, value FROM observation WHERE target_date = ?",
                rs -> {
                    try {
                        result.get(Series.fromCode(rs.getString("series")))[rs.getInt("slot")] = rs.getDouble("value");
                    } catch (IllegalArgumentException ignored) {
                        // このアプリが知らない系列（将来追加したもの）は表示しない
                    }
                },
                Date.valueOf(date));
        return result;
    }

    public Optional<String> findMethod(Series series, LocalDate date) {
        return jdbc.query("SELECT method FROM observation WHERE series = ? AND target_date = ? AND method IS NOT NULL LIMIT 1",
                (rs, n) -> rs.getString(1), series.code(), Date.valueOf(date)).stream().findFirst();
    }

    public int countDay(Series series, LocalDate date) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM observation WHERE series = ? AND target_date = ?",
                Integer.class, series.code(), Date.valueOf(date));
        return n == null ? 0 : n;
    }

    public Optional<LocalDate> latestDate(Series series) {
        Date d = jdbc.queryForObject("SELECT MAX(target_date) FROM observation WHERE series = ?",
                Date.class, series.code());
        return Optional.ofNullable(d).map(Date::toLocalDate);
    }

    /**
     * 期間内で「実績」と「比較する系列」の両方がそろっているコマについて、絶対パーセント誤差の平均を返す。
     */
    public Optional<ErrorSummary> meanAbsolutePercentError(Series predicted, LocalDate from, LocalDate to) {
        return jdbc.query("""
                SELECT AVG(ABS(p.value - a.value) / a.value) * 100 AS mape,
                       COUNT(*) AS n_slots, COUNT(DISTINCT a.target_date) AS n_days
                  FROM observation a
                  JOIN observation p ON p.target_date = a.target_date AND p.slot = a.slot AND p.series = ?
                 WHERE a.series = ? AND a.target_date BETWEEN ? AND ? AND a.value > 0
                """,
                (rs, n) -> new ErrorSummary(rs.getDouble("mape"), rs.getInt("n_slots"), rs.getInt("n_days")),
                predicted.code(), Series.TEPCO_ACTUAL.code(), Date.valueOf(from), Date.valueOf(to))
                .stream().filter(e -> e.slots() > 0).findFirst();
    }

    public record ErrorSummary(double mape, int slots, int days) {
    }
}
