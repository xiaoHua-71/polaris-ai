package com.xiaohua.polaris.config;

import java.net.URI;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class ModelConfigValidator implements InitializingBean {

    private final String apiKey;
    private final String baseUrl;
    private final String model;

    public ModelConfigValidator(@Value("${spring.ai.openai.api-key:}") String apiKey,
            @Value("${spring.ai.openai.base-url:}") String baseUrl,
            @Value("${spring.ai.openai.chat.options.model:}") String model) {
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
    }

    @Override
    public void afterPropertiesSet() {
        if (!StringUtils.hasText(apiKey)) {
            throw new IllegalStateException(
                    "缺少模型 API key：请设置 DEEPSEEK_API_KEY（spring.ai.openai.api-key）");
        }
        if (!StringUtils.hasText(model)) {
            throw new IllegalStateException(
                    "缺少模型名：请设置 DEEPSEEK_MODEL（spring.ai.openai.chat.options.model）");
        }
        if (!StringUtils.hasText(baseUrl)) {
            throw new IllegalStateException("缺少模型地址：请设置 spring.ai.openai.base-url");
        }
        URI uri;
        try {
            uri = URI.create(baseUrl);
        }
        catch (IllegalArgumentException ex) {
            throw new IllegalStateException("spring.ai.openai.base-url 不是合法 URL：" + baseUrl, ex);
        }
        String scheme = uri.getScheme();
        if (!uri.isAbsolute() || uri.getHost() == null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalStateException("spring.ai.openai.base-url 必须是 http/https 绝对地址：" + baseUrl);
        }
    }
}
