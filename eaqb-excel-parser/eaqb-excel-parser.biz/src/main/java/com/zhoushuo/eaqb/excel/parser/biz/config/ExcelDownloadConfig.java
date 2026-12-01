package com.zhoushuo.eaqb.excel.parser.biz.config;

import jakarta.validation.constraints.Min;
import lombok.Data;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.validation.annotation.Validated;

import java.util.concurrent.TimeUnit;

@Data
@Validated
@Configuration
@ConfigurationProperties(prefix = "excel.download")
public class ExcelDownloadConfig {
    // 默认值限制故障请求的等待时间，可在 Nacos 中按部署环境覆盖。
    @Min(1)
    private int connectTimeoutMs = 10_000;
    @Min(1)
    private int connectionRequestTimeoutMs = 10_000;
    @Min(1)
    private int socketTimeoutMs = 60_000;
    @Min(1)
    private int maxConnections = 20;
    @Min(1)
    private int maxConnectionsPerRoute = 2;

    @Bean(destroyMethod = "close")
    public CloseableHttpClient excelDownloadHttpClient() {
        return HttpClients.custom()
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setConnectTimeout(connectTimeoutMs)
                        .setConnectionRequestTimeout(connectionRequestTimeoutMs)
                        .setSocketTimeout(socketTimeoutMs)
                        .build())
                .setMaxConnTotal(maxConnections)
                .setMaxConnPerRoute(maxConnectionsPerRoute)
                .evictExpiredConnections()
                .evictIdleConnections(30, TimeUnit.SECONDS)
                .build();
    }
}
