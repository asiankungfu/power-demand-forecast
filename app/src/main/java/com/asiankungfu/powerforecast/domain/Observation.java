package com.asiankungfu.powerforecast.domain;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 30分コマ1つ分の値。
 *
 * @param series 系列の種類
 * @param date   対象日（日本時間）
 * @param slot   時間コマ（1 = 0:00〜0:30、48 = 23:30〜24:00）
 * @param value  値（単位は系列による）
 */
public record Observation(Series series, LocalDate date, int slot, double value) {

    public static final int SLOTS_PER_DAY = 48;

    public Observation {
        Objects.requireNonNull(series, "series");
        Objects.requireNonNull(date, "date");
        if (slot < 1 || slot > SLOTS_PER_DAY) {
            throw new IllegalArgumentException("時間コマは1〜48です: " + slot);
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("値が数値ではありません: " + value);
        }
    }

    /** コマの開始時刻（"HH:mm"）。 */
    public static String slotStart(int slot) {
        int minutes = (slot - 1) * 30;
        return String.format("%02d:%02d", minutes / 60, minutes % 60);
    }
}
