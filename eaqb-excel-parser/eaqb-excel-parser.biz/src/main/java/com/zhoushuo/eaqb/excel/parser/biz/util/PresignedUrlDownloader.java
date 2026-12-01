package com.zhoushuo.eaqb.excel.parser.biz.util;
import org.apache.http.HttpEntity;
import org.apache.http.HttpStatus;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.impl.client.CloseableHttpClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

@Component
public class PresignedUrlDownloader {
    private final CloseableHttpClient httpClient;

    public PresignedUrlDownloader(@Qualifier("excelDownloadHttpClient") CloseableHttpClient httpClient) {
        this.httpClient = httpClient;
    }

    /**
     * 关闭返回的流时，一并关闭 HTTP 响应。
     */
    public InputStream downloadFromUrl(String presignedUrl) throws IOException {
        DownloadedExcelResource resource = downloadWithResponse(presignedUrl);
        return new FilterInputStream(resource.getInputStream()) {
            @Override
            public void close() throws IOException {
                resource.close();
            }
        };
    }

    /**
     * 直接下载为字节数组（适用于小文件）
     */
    public byte[] downloadAsBytes(String presignedUrl) throws IOException {
        try (InputStream is = downloadFromUrl(presignedUrl)) {
            return is.readAllBytes();
        }
    }

    /**
     * 流式下载，由调用者通过 try-with-resources 关闭返回值。
     */
    public DownloadedExcelResource downloadWithResponse(String presignedUrl) throws IOException {
        HttpGet httpGet = new HttpGet(presignedUrl);
        CloseableHttpResponse response = httpClient.execute(httpGet);

        try {
            int status = response.getStatusLine().getStatusCode();
            if (status != HttpStatus.SC_OK) {
                throw new IOException("下载失败，HTTP状态码: " + status);
            }
            HttpEntity entity = response.getEntity();
            if (entity == null) {
                throw new IOException("下载失败，HTTP响应体为空");
            }
            InputStream inputStream = entity.getContent();
            if (inputStream == null) {
                throw new IOException("下载失败，HTTP响应流为空");
            }
            return new DownloadedExcelResource(inputStream, response);
        } catch (IOException | RuntimeException | Error failure) {
            try {
                response.close();
            } catch (IOException closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
    }


}
