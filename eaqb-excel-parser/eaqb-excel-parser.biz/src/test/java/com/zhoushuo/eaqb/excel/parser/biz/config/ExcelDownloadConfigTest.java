package com.zhoushuo.eaqb.excel.parser.biz.config;

import com.zhoushuo.eaqb.excel.parser.biz.util.PresignedUrlDownloader;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExcelDownloadConfigTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(ExcelDownloadConfig.class, PresignedUrlDownloader.class);

    @Test
    void config_shouldBindPropertiesAndCloseClientWithContext() {
        AtomicReference<CloseableHttpClient> client = new AtomicReference<>();
        runner.withPropertyValues("excel.download.connect-timeout-ms=1234",
                "excel.download.connection-request-timeout-ms=2345", "excel.download.socket-timeout-ms=3456",
                "excel.download.max-connections=12", "excel.download.max-connections-per-route=4")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(PresignedUrlDownloader.class);
                    ExcelDownloadConfig config = context.getBean(ExcelDownloadConfig.class);
                    assertThat(config.getConnectTimeoutMs()).isEqualTo(1234);
                    assertThat(config.getConnectionRequestTimeoutMs()).isEqualTo(2345);
                    assertThat(config.getSocketTimeoutMs()).isEqualTo(3456);
                    assertThat(config.getMaxConnections()).isEqualTo(12);
                    assertThat(config.getMaxConnectionsPerRoute()).isEqualTo(4);
                    client.set(context.getBean(CloseableHttpClient.class));
                });

        assertThrows(IllegalStateException.class,
                () -> client.get().execute(new HttpGet("http://127.0.0.1/file")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"connect-timeout-ms", "connection-request-timeout-ms", "socket-timeout-ms",
            "max-connections", "max-connections-per-route"})
    void config_shouldRejectUnboundedTimeoutOrEmptyPool(String property) {
        runner.withPropertyValues("excel.download." + property + "=0")
                .run(context -> assertThat(context).hasFailed());
    }
}
