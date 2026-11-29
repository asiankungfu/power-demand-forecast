package com.asiankungfu.powerforecast.source;

/** 外部データの取得に失敗したことを表す例外。原因を追えるよう取得先の名前を必ず含める。 */
public class SourceException extends RuntimeException {

    public SourceException(String message) {
        super(message);
    }

    public SourceException(String message, Throwable cause) {
        super(message, cause);
    }
}
