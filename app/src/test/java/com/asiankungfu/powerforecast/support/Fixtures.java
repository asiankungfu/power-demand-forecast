package com.asiankungfu.powerforecast.support;

import com.asiankungfu.powerforecast.config.AppProperties;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** テスト用の架空データ。本物の東京電力のデータではない。 */
public final class Fixtures {

    public static final String SAMPLE_CSV = """
            ファイル更新日(yyyymmdd),ファイル更新時間(HH:MI:SS),対象年月日(yyyymmdd)
            20261128,18:30:00,20261127
            日付(yyyymmdd),時間コマ(1～48),時間帯_自(HH:MI),時間帯_至(HH:MI),エリア総需要量[30分kWh],エリア総発電量[30分kWh],エリア風力・太陽光発電量[30分kWh]
            20261127,1,00:00,00:30,12345678,13000000,0
            20261127,2,00:30,01:00,12000000,12500000,0
            20261127,3,01:00,01:30,0,0,0
            """;

    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    private Fixtures() {
    }

    public static AppProperties defaultProperties() {
        return new AppProperties(
                new AppProperties.Tepco("https://www4.tepco.co.jp/forecast/html/images/AREA_{yyyymm}.zip",
                        "https://www4.tepco.co.jp/forecast/html/images/AREA_ONCE_YOSOKU.csv"),
                new AppProperties.Weather("https://previous-runs-api.open-meteo.com/v1/forecast",
                        35.6895, 139.6917, "jma_seamless", "temperature_2m_previous_day2"),
                new AppProperties.Holidays("https://www8.cao.go.jp/chosei/shukujitsu/syukujitsu.csv"),
                new AppProperties.Security(""),
                new AppProperties.Http("test", Duration.ofSeconds(5)));
    }

    /** 1日分の CSV。需要はコマと日付から決まる値にして、テストで検算できるようにする。 */
    public static String dayCsv(LocalDate date) {
        StringBuilder sb = new StringBuilder();
        sb.append("ファイル更新日(yyyymmdd),ファイル更新時間(HH:MI:SS),対象年月日(yyyymmdd)\n");
        sb.append(date.plusDays(1).format(YYYYMMDD)).append(",18:30:00,").append(date.format(YYYYMMDD)).append('\n');
        sb.append("日付(yyyymmdd),時間コマ(1～48),時間帯_自(HH:MI),時間帯_至(HH:MI),エリア総需要量[30分kWh],")
                .append("エリア総発電量[30分kWh],エリア風力・太陽光発電量[30分kWh]\n");
        for (int slot = 1; slot <= 48; slot++) {
            sb.append(date.format(YYYYMMDD)).append(',').append(slot).append(",00:00,00:30,")
                    .append(demand(date, slot)).append(",0,0\n");
        }
        return sb.toString();
    }

    public static long demand(LocalDate date, int slot) {
        return 10_000_000L + slot * 10_000L + date.getDayOfMonth() * 100L;
    }

    /** start から days 日分の 実績・予測 ファイルを入れた月別 ZIP（Shift_JIS）。 */
    public static byte[] monthZip(LocalDate start, int days) {
        try (ByteArrayOutputStream buf = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(buf)) {
            Charset sjis = Charset.forName("windows-31j");
            for (int i = 0; i < days; i++) {
                LocalDate d = start.plusDays(i);
                for (String kind : new String[] {"JISEKI", "YOSOKU", "BGKEI"}) {
                    zip.putNextEntry(new ZipEntry(d.format(YYYYMMDD) + "_AREA_" + kind + ".csv"));
                    zip.write(dayCsv(d).getBytes(sjis));
                    zip.closeEntry();
                }
            }
            zip.finish();
            return buf.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Open-Meteo の応答（毎時 10℃）。 */
    public static String openMeteoJson(LocalDate from, LocalDate to) {
        StringBuilder times = new StringBuilder();
        StringBuilder temps = new StringBuilder();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            for (int h = 0; h < 24; h++) {
                if (times.length() > 0) {
                    times.append(',');
                    temps.append(',');
                }
                times.append('"').append(d).append(String.format("T%02d:00", h)).append('"');
                temps.append("10.0");
            }
        }
        return "{\"hourly\":{\"time\":[" + times + "],\"temperature_2m_previous_day2\":[" + temps + "]}}";
    }
}
