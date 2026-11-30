package com.xiaohua.polaris.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelConfigValidatorTests {

    @Test
    void rejectsMissingApiKey() {
        var validator = new ModelConfigValidator(" ", "https://api.deepseek.com", "deepseek-chat");

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DEEPSEEK_API_KEY");
    }

    @Test
    void rejectsMissingModel() {
        var validator = new ModelConfigValidator("key", "https://api.deepseek.com", " ");

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DEEPSEEK_MODEL");
    }

    @Test
    void rejectsInvalidBaseUrl() {
        var validator = new ModelConfigValidator("key", "not a url", "deepseek-chat");

        assertThatThrownBy(validator::afterPropertiesSet)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("base-url");
    }

    @Test
    void acceptsValidConfiguration() {
        var validator = new ModelConfigValidator("key", "https://api.deepseek.com", "deepseek-chat");

        assertThatCode(validator::afterPropertiesSet).doesNotThrowAnyException();
    }
}
