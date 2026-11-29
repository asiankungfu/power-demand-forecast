package com.asiankungfu.powerforecast.source;

import com.asiankungfu.powerforecast.config.AppProperties;
import java.net.URI;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Spring の RestClient を使った実装。User-Agent に連絡先を入れ、タイムアウトを必ず設定する。 */
@Component
public class RestClientHttpFetcher implements HttpFetcher {

    private static final Logger log = LoggerFactory.getLogger(RestClientHttpFetcher.class);

    private final RestClient client;

    public RestClientHttpFetcher(RestClient.Builder builder, AppProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(props.http().timeout());
        factory.setReadTimeout(props.http().timeout());
        this.client = builder
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, props.http().userAgent())
                .build();
    }

    @Override
    public Optional<byte[]> get(URI uri) {
        long started = System.nanoTime();
        try {
            byte[] body = client.get().uri(uri).retrieve().body(byte[].class);
            log.info("外部取得 成功 uri={} bytes={} elapsed_ms={}", uri,
                    body == null ? 0 : body.length, (System.nanoTime() - started) / 1_000_000);
            return Optional.ofNullable(body);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().isSameCodeAs(HttpStatus.NOT_FOUND)) {
                log.info("外部取得 未公開(404) uri={}", uri);
                return Optional.empty();
            }
            throw new SourceException("HTTP " + e.getStatusCode().value() + " : " + uri, e);
        } catch (RestClientException e) {
            throw new SourceException("通信エラー : " + uri, e);
        }
    }
}
