package com.turtlewiki.frpadmin.common;

import com.turtlewiki.frpadmin.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class PublicUrlService {

    private final AppProperties properties;

    public String baseUrl(HttpServletRequest request) {
        String configured = properties.getPublicBaseUrl();
        if (StringUtils.hasText(configured)) {
            return configured.trim().replaceAll("/+$", "");
        }
        String scheme = request.getHeader("X-Forwarded-Proto");
        if (!StringUtils.hasText(scheme)) {
            scheme = request.getScheme();
        }
        String host = request.getHeader("X-Forwarded-Host");
        if (!StringUtils.hasText(host)) {
            host = request.getHeader("Host");
        }
        if (!StringUtils.hasText(host)) {
            host = request.getServerName() + ":" + request.getServerPort();
        }
        return scheme + "://" + host;
    }
}
