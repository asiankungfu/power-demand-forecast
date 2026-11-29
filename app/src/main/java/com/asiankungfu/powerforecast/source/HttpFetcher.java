package com.asiankungfu.powerforecast.source;

import java.net.URI;
import java.util.Optional;

/**
 * HTTP で取得する部分だけを切り出したもの。テストでは偽物に差し替えて、
 * ネットワークにつながずに取得元クラスの動きを確かめる。
 */
public interface HttpFetcher {

    /**
     * URI の中身を返す。404（まだ公開されていない）のときは空を返す。
     *
     * @throws SourceException それ以外のエラー
     */
    Optional<byte[]> get(URI uri);
}
