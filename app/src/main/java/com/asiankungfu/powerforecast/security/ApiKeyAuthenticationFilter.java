package com.asiankungfu.powerforecast.security;

import com.asiankungfu.powerforecast.config.AppProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * X-API-Key ヘッダの API キーで認証する。
 *
 * <ul>
 *   <li>サーバーには平文のキーを置かず、SHA-256 のハッシュだけを環境変数で持つ</li>
 *   <li>比較は MessageDigest.isEqual（処理時間からキーを推測されにくい比較）</li>
 *   <li>一致すれば ROLE_ADMIN を付ける。一致しなければ何も付けない（後段の認可で 401/403 になる）</li>
 * </ul>
 */
public class ApiKeyAuthenticationFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-API-Key";
    private static final Logger log = LoggerFactory.getLogger(ApiKeyAuthenticationFilter.class);

    private final byte[] adminKeyHash;

    public ApiKeyAuthenticationFilter(AppProperties props) {
        String hex = props.security().adminKeySha256().strip().toLowerCase(Locale.ROOT);
        this.adminKeyHash = hex.isEmpty() ? null : HexFormat.of().parseHex(hex);
        if (adminKeyHash == null) {
            log.warn("管理用 API キーが設定されていません（APP_SECURITY_ADMIN_KEY_SHA256）。管理用 API は使えません");
        }
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(HEADER);
        if (presented != null && adminKeyHash != null
                && MessageDigest.isEqual(sha256(presented), adminKeyHash)) {
            var auth = new UsernamePasswordAuthenticationToken(
                    "admin-key", null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")));
            SecurityContextHolder.getContext().setAuthentication(auth);
        } else if (presented != null) {
            log.warn("API キーが一致しません path={}", request.getRequestURI());
        }
        chain.doFilter(request, response);
    }

    public static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
