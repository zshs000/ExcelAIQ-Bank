package com.zhoushuo.eaqb.excel.parser.biz.util;

import com.sun.net.httpserver.HttpServer;
import com.zhoushuo.eaqb.excel.parser.biz.config.ExcelDownloadConfig;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.conn.ConnectionPoolTimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PresignedUrlDownloaderTest {
    private static final byte[] CONTENT = "Excel download content".getBytes(StandardCharsets.UTF_8);
    private HttpServer server;
    private String url;
    private CloseableHttpClient httpClient;
    private PresignedUrlDownloader downloader;

    @BeforeEach
    void setUp() throws Exception {
        httpClient = new ExcelDownloadConfig().excelDownloadHttpClient();
        downloader = new PresignedUrlDownloader(httpClient);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/file", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, CONTENT.length);
                exchange.getResponseBody().write(CONTENT);
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/file";
    }

    @AfterEach
    void tearDown() throws Exception {
        server.stop(0);
        httpClient.close();
    }

    @Test
    void downloadFromUrl_shouldKeepStreamReadableUntilCallerClosesIt() throws Exception {
        try (InputStream stream = downloader.downloadFromUrl(url)) {
            assertArrayEquals(CONTENT, stream.readAllBytes());
        }
    }

    @Test
    void downloadAsBytes_shouldReadCompleteResponse() throws Exception {
        assertArrayEquals(CONTENT, downloader.downloadAsBytes(url));
    }

    @Test
    void download_shouldReleasePoolConnectionAfterRejectedResponse() throws Exception {
        server.createContext("/missing", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(404, -1);
            }
        });
        useSingleConnectionClient();

        for (int i = 0; i < 3; i++) {
            IOException failure = assertThrows(IOException.class,
                    () -> downloader.downloadWithResponse(url.replace("/file", "/missing")));
            assertTrue(failure.getMessage().contains("404"));
        }
        assertArrayEquals(CONTENT, downloader.downloadAsBytes(url));
    }

    @Test
    void download_shouldBoundPoolWaitAndReuseConnectionAfterClosingStream() throws Exception {
        useSingleConnectionClient();
        try (InputStream first = downloader.downloadFromUrl(url)) {
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(ConnectionPoolTimeoutException.class, () -> downloader.downloadWithResponse(url)));
        }
        assertArrayEquals(CONTENT, downloader.downloadAsBytes(url));
    }

    @Test
    void download_shouldTimeOutWhenResponseBodyStopsArriving() throws Exception {
        useSingleConnectionClient();
        CountDownLatch releaseBody = addStalledResponse();
        try (DownloadedExcelResource resource = downloader.downloadWithResponse(url.replace("/file", "/stalled"))) {
            assertEquals(1, resource.getInputStream().read());
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThrows(SocketTimeoutException.class, () -> resource.getInputStream().read()));
        } finally {
            releaseBody.countDown();
        }
        assertArrayEquals(CONTENT, downloader.downloadAsBytes(url));
    }

    @Test
    void close_shouldAbortUnreadBodyWithoutWaitingForRemainingBytes() throws Exception {
        CountDownLatch releaseBody = addStalledResponse();
        try (InputStream stream = downloader.downloadFromUrl(url.replace("/file", "/stalled"))) {
            assertEquals(1, stream.read());
            assertTimeoutPreemptively(Duration.ofSeconds(3), stream::close);
        } finally {
            releaseBody.countDown();
        }
        assertArrayEquals(CONTENT, downloader.downloadAsBytes(url));
    }

    private void useSingleConnectionClient() throws IOException {
        httpClient.close();
        ExcelDownloadConfig config = new ExcelDownloadConfig();
        config.setMaxConnections(1);
        config.setMaxConnectionsPerRoute(1);
        config.setConnectionRequestTimeoutMs(150);
        config.setSocketTimeoutMs(150);
        httpClient = config.excelDownloadHttpClient();
        downloader = new PresignedUrlDownloader(httpClient);
    }

    private CountDownLatch addStalledResponse() {
        CountDownLatch releaseBody = new CountDownLatch(1);
        server.createContext("/stalled", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 100);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
                try {
                    releaseBody.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        return releaseBody;
    }
}
