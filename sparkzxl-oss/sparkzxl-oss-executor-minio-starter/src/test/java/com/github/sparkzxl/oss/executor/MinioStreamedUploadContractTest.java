package com.github.sparkzxl.oss.executor;

import com.github.sparkzxl.oss.client.CustomMinioClient;
import com.github.sparkzxl.oss.client.OssClient;
import com.github.sparkzxl.oss.properties.Configuration;
import com.google.common.collect.Multimap;
import io.minio.ObjectWriteResponse;
import io.minio.PutObjectArgs;
import io.minio.UploadPartResponse;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.CompletableFuture;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MinIO 服务端中转流式上传契约测试：会话创建、单片流式与单对象流式回传供应商 ETag。
 *
 * @author zhouxinlei
 * @since 2026-12-12
 */
public class MinioStreamedUploadContractTest {

    private static MinioExecutor executor(CustomMinioClient raw) {
        return new MinioExecutor(new OssClient<CustomMinioClient>() {
            @Override
            public CustomMinioClient getClient() {
                return raw;
            }

            @Override
            public Configuration getConfiguration() {
                Configuration configuration = new Configuration();
                configuration.setClientId("test");
                configuration.setClientType("minio");
                configuration.setBucketName("test-bucket");
                configuration.setEndpoint("http://127.0.0.1:9000");
                return configuration;
            }

            @Override
            public void close() {
            }
        });
    }

    /**
     * 验证服务端中转创建分片会话直接返回供应商 uploadId，不生成预签名地址。
     */
    @Test
    public void createMultipartUploadReturnsProviderSessionOnly() throws Exception {
        CustomMinioClient raw = mock(CustomMinioClient.class);
        when(raw.initMultiPartUpload(eq("test-bucket"), isNull(), eq("file"), any(Multimap.class), isNull()))
                .thenReturn("upload-1");
        String uploadId = executor(raw).createMultipartUpload("test-bucket", "file", "text/plain");
        assertEquals("upload-1", uploadId);
        verify(raw).initMultiPartUpload(eq("test-bucket"), isNull(), eq("file"), any(Multimap.class), isNull());
    }

    /**
     * 验证流式单片委托供应商客户端并回传 ETag。
     */
    @Test
    public void uploadPartDelegatesStreamAndReturnsEtag() throws Exception {
        CustomMinioClient raw = mock(CustomMinioClient.class);
        UploadPartResponse response = mock(UploadPartResponse.class);
        when(response.etag()).thenReturn("etag-part2");
        when(raw.uploadPartStreamAsync(
                        anyString(), anyString(), any(InputStream.class), anyLong(), anyString(), anyInt()))
                .thenReturn(CompletableFuture.completedFuture(response));
        byte[] payload = new byte[] { 1, 2, 3 };
        String etag =
                executor(raw)
                        .uploadPart(
                                "test-bucket",
                                "file",
                                "upload-1",
                                2,
                                new ByteArrayInputStream(payload),
                                payload.length);
        assertEquals("etag-part2", etag);
        verify(raw)
                .uploadPartStreamAsync(
                        eq("test-bucket"), eq("file"), any(InputStream.class), eq((long) payload.length), eq("upload-1"), eq(2));
    }

    /**
     * 验证流式单对象委托供应商客户端并回传 ETag。
     */
    @Test
    public void putObjectDelegatesStreamAndReturnsEtag() throws Exception {
        CustomMinioClient raw = mock(CustomMinioClient.class);
        ObjectWriteResponse response = mock(ObjectWriteResponse.class);
        when(response.etag()).thenReturn("etag-single");
        when(raw.putObject(any(PutObjectArgs.class)))
                .thenReturn(CompletableFuture.completedFuture(response));
        byte[] payload = new byte[] { 4, 5 };
        String etag =
                executor(raw)
                        .putObject(
                                "test-bucket",
                                "file",
                                new ByteArrayInputStream(payload),
                                payload.length,
                                "text/plain");
        assertEquals("etag-single", etag);
        verify(raw).putObject(any(PutObjectArgs.class));
    }
}
