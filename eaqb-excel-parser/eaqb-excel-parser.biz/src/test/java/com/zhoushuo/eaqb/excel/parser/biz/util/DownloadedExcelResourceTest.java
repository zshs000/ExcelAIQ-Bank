package com.zhoushuo.eaqb.excel.parser.biz.util;

import org.apache.http.HttpEntity;
import org.apache.http.ProtocolVersion;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.message.BasicStatusLine;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DownloadedExcelResourceTest {
    @Test
    void failedOpeningBody_shouldCloseResponseAndPreserveOriginalException() throws Exception {
        CloseableHttpClient client = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        HttpEntity entity = mock(HttpEntity.class);
        IOException readFailure = new IOException("cannot open body");
        IOException closeFailure = new IOException("cannot close response");
        when(client.execute(any(HttpUriRequest.class))).thenReturn(response);
        when(response.getStatusLine()).thenReturn(new BasicStatusLine(new ProtocolVersion("HTTP", 1, 1), 200, "OK"));
        when(response.getEntity()).thenReturn(entity);
        when(entity.getContent()).thenThrow(readFailure);
        doThrow(closeFailure).when(response).close();

        IOException thrown = assertThrows(IOException.class,
                () -> new PresignedUrlDownloader(client).downloadWithResponse("http://localhost/file"));

        assertSame(readFailure, thrown);
        assertArrayEquals(new Throwable[]{closeFailure}, thrown.getSuppressed());
        verify(response).close();
    }

    @Test
    void missingBody_shouldCloseResponse() throws Exception {
        CloseableHttpClient client = mock(CloseableHttpClient.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        when(client.execute(any(HttpUriRequest.class))).thenReturn(response);
        when(response.getStatusLine()).thenReturn(new BasicStatusLine(new ProtocolVersion("HTTP", 1, 1), 200, "OK"));

        assertThrows(IOException.class,
                () -> new PresignedUrlDownloader(client).downloadWithResponse("http://localhost/file"));

        verify(response).close();
    }

    @Test
    void close_shouldCloseBothResourcesEvenWhenEachFails() throws Exception {
        InputStream stream = mock(InputStream.class);
        CloseableHttpResponse response = mock(CloseableHttpResponse.class);
        IOException responseFailure = new IOException("response failed");
        IOException streamFailure = new IOException("stream failed");
        doThrow(responseFailure).when(response).close();
        doThrow(streamFailure).when(stream).close();

        IOException thrown = assertThrows(IOException.class,
                () -> new DownloadedExcelResource(stream, response).close());

        assertSame(responseFailure, thrown);
        assertArrayEquals(new Throwable[]{streamFailure}, thrown.getSuppressed());
        verify(response).close();
        verify(stream).close();
    }
}
