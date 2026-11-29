package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.domain.Observation;
import com.asiankungfu.powerforecast.domain.Series;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.ByteBuffer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 東京電力「エリア需要・発電情報」CSV の解析（Python 側の tepco.parse_csv と同じ規則）。
 *
 * <pre>
 * 1行目: ファイル更新日,ファイル更新時間,対象年月日
 * 2行目: その値
 * 3行目: 日付,時間コマ,時間帯_自,時間帯_至,エリア総需要量[30分kWh],...
 * 以降 : 48行
 * </pre>
 * 実績ファイルの将来時間帯は 0 なので、0 以下は「未確定」として捨てる。
 */
public final class TepcoAreaCsvParser {

    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;
    private static final Charset SHIFT_JIS = Charset.forName("windows-31j");

    private TepcoAreaCsvParser() {
    }

    /** UTF-8 として正しく読めなければ Shift_JIS（windows-31j）として読む。 */
    public static String decode(byte[] raw) {
        try {
            String s = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(raw)).toString();
            return s.startsWith("﻿") ? s.substring(1) : s;
        } catch (CharacterCodingException e) {
            return new String(raw, SHIFT_JIS);
        }
    }

    public static List<Observation> parse(String text, Series series) {
        String[] lines = text.split("\\R");
        int header = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].strip().startsWith("日付")) {
                header = i;
                break;
            }
        }
        if (header < 0) {
            throw new SourceException("東京電力CSV: 見出し行（日付,時間コマ,...）が見つかりません");
        }
        String[] cols = lines[header].split(",", -1);
        int demandCol = -1;
        for (int i = 0; i < cols.length; i++) {
            if (cols[i].strip().startsWith("エリア総需要量")) {
                demandCol = i;
                break;
            }
        }
        if (demandCol < 0) {
            throw new SourceException("東京電力CSV: エリア総需要量の列が見つかりません");
        }

        List<Observation> result = new ArrayList<>();
        for (int i = header + 1; i < lines.length; i++) {
            String[] c = lines[i].split(",", -1);
            if (c.length <= demandCol || c[0].isBlank()) {
                continue;
            }
            LocalDate date = LocalDate.parse(c[0].strip(), YYYYMMDD);
            int slot = Integer.parseInt(c[1].strip());
            if (slot < 1 || slot > Observation.SLOTS_PER_DAY) {
                throw new SourceException("東京電力CSV: 時間コマが範囲外です: " + slot);
            }
            double demand = Double.parseDouble(c[demandCol].strip().replace("\"", ""));
            if (demand > 0) {
                result.add(new Observation(series, date, slot, demand));
            }
        }
        return result;
    }
}
