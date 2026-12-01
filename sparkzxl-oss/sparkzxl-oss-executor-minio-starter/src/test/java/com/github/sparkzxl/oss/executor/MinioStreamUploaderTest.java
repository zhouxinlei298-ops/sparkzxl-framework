package com.github.sparkzxl.oss.executor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.sparkzxl.oss.client.CustomMinioClient;
import com.github.sparkzxl.oss.client.OssClient;
import com.github.sparkzxl.oss.entity.OssMetadata;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.support.OssException;
import com.google.common.collect.Multimap;
import io.minio.StatObjectArgs;
import io.minio.StatObjectResponse;
import io.minio.UploadPartResponse;
import io.minio.messages.Part;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 MinIO 流式分片写入：单片退化为单次 PUT、分片编号与末片、在途背压、失败与关闭时的中止。
 *
 * @author zhouxinlei
 * @since 2026-12-01
 * @see OssOperationContextManager
 */
public class MinioStreamUploaderTest {

    /**
     * 测试用分片大小，直接构造句柄以绕过执行器的 5MiB 下限。
     */
    private static final int PART = 1024;

    private static Configuration config() {
        Configuration c = new Configuration();
        c.setClientId("test");
        c.setClientType("minio");
        c.setEndpoint("http://localhost:9000");
        c.setBucketName("bucket");
        return c;
    }

    private static MinioExecutor executor(CustomMinioClient raw) {
        return new MinioExecutor(new OssClient<CustomMinioClient>() {

            /**
             * 获取当前代际持有的原生客户端
             * @return 当前代际持有的原生客户端
             */
            public CustomMinioClient getClient() {
                return raw;
            }

            /**
             * 获取已解析的配置快照
             * @return 已解析的配置快照
             */
            public Configuration getConfiguration() {
                return config();
            }

            /**
             * 关闭当前资源并释放持有的引用。
             */
            public void close() {
            }
        });
    }

    private static CustomMinioClient client(long storedSize) throws Exception {
        CustomMinioClient raw = mock(CustomMinioClient.class);
        StatObjectResponse stat = mock(StatObjectResponse.class);
        when(stat.size()).thenReturn(storedSize);
        when(stat.contentType()).thenReturn("text/plain");
        when(stat.lastModified()).thenReturn(ZonedDateTime.now());
        when(stat.etag()).thenReturn("object-etag");
        when(raw.statObject(any(StatObjectArgs.class))).thenReturn(CompletableFuture.completedFuture(stat));
        when(raw.uploadWholeObjectAsync(anyString(), anyString(), any(byte[].class), anyString()))
                .thenAnswer(invocation -> CompletableFuture.completedFuture(null));
        when(raw.initMultiPartUpload(anyString(), isNull(), anyString(), any(Multimap.class), isNull()))
                .thenReturn("upload-1");
        return raw;
    }

    private static UploadPartResponse part(String etag) {
        UploadPartResponse response = mock(UploadPartResponse.class);
        when(response.etag()).thenReturn(etag);
        return response;
    }

    private static void stubCompletedParts(CustomMinioClient raw) throws Exception {
        when(raw.uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), anyInt()))
                .thenAnswer(invocation -> CompletableFuture.completedFuture(part("etag-" + invocation.getArgument(4))));
    }

    private static List<Integer> lengths(List<byte[]> bodies) {
        List<Integer> lengths = new ArrayList<>();
        for (byte[] body : bodies) {
            lengths.add(body.length);
        }
        return lengths;
    }

    private static OssStreamUploader uploader(CustomMinioClient raw, int maxInFlight) {
        return new MinioStreamUploader(executor(raw), raw, "bucket", "file.bin", "text/plain", PART, maxInFlight);
    }

    /**
     * 验证总量不超过一片时只发一次完整 PUT，不进入分片模式。
     */
    @Test
    public void withinOnePartIsSinglePut() throws Exception {
        CustomMinioClient raw = client(300);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[300], 0, 300);
        OssMetadata metadata = uploader.finish();
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(raw)
                .uploadWholeObjectAsync(eq("bucket"), eq("file.bin"), body.capture(), eq("text/plain"));
        assertEquals(300, body.getValue().length);
        verify(raw, never()).initMultiPartUpload(any(), any(), any(), any(), any());
        verify(raw, never()).mergeMultipartUpload(any(), any(), any(), any(), any(), any(), any());
        assertEquals(300, metadata.getSize());
        assertEquals("object-etag", metadata.getEtag());
    }

    /**
     * 验证没有写入字节时生成空对象。
     */
    @Test
    public void emptyStreamIsZeroLengthPut() throws Exception {
        CustomMinioClient raw = client(0);
        OssMetadata metadata = uploader(raw, 2).finish();
        ArgumentCaptor<byte[]> body = ArgumentCaptor.forClass(byte[].class);
        verify(raw).uploadWholeObjectAsync(eq("bucket"), eq("file.bin"), body.capture(), eq("text/plain"));
        assertEquals(0, body.getValue().length);
        assertEquals(0, metadata.getSize());
    }

    /**
     * 验证恰好一片仍走单次 PUT。
     */
    @Test
    public void exactlyOnePartStaysSinglePut() throws Exception {
        CustomMinioClient raw = client(PART);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[PART], 0, PART);
        uploader.finish();
        verify(raw).uploadWholeObjectAsync(eq("bucket"), eq("file.bin"), any(byte[].class), eq("text/plain"));
        verify(raw, never()).initMultiPartUpload(any(), any(), any(), any(), any());
    }

    /**
     * 验证超过一片后分片按 1 起连续编号、末片取实际长度，并以真实 ETag 清单合并。
     */
    @Test
    public void beyondOnePartIsNumberedMultipartWithTailPart() throws Exception {
        CustomMinioClient raw = client(2500);
        stubCompletedParts(raw);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[1000], 0, 1000);
        uploader.write(new byte[1000], 0, 1000);
        uploader.write(new byte[500], 0, 500);
        OssMetadata metadata = uploader.finish();
        ArgumentCaptor<byte[]> bodies = ArgumentCaptor.forClass(byte[].class);
        ArgumentCaptor<Integer> numbers = ArgumentCaptor.forClass(Integer.class);
        verify(raw, times(3))
                .uploadPartBytesAsync(eq("bucket"), eq("file.bin"), bodies.capture(), eq("upload-1"), numbers.capture());
        assertEquals(Arrays.asList(1, 2, 3), numbers.getAllValues());
        assertEquals(Arrays.asList(1024, 1024, 452), lengths(bodies.getAllValues()));
        ArgumentCaptor<Multimap> headers = ArgumentCaptor.forClass(Multimap.class);
        verify(raw).initMultiPartUpload(eq("bucket"), isNull(), eq("file.bin"), headers.capture(), isNull());
        assertEquals("[text/plain]", headers.getValue().get("Content-Type").toString());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Part[]> parts = ArgumentCaptor.forClass(Part[].class);
        verify(raw)
                .mergeMultipartUpload(eq("bucket"), isNull(), eq("file.bin"), eq("upload-1"), parts.capture(), isNull(), isNull());
        assertEquals(3, parts.getValue().length);
        assertEquals(1, parts.getValue()[0].partNumber());
        assertEquals("etag-2", parts.getValue()[1].etag());
        assertEquals(3, parts.getValue()[2].partNumber());
        verify(raw, never()).uploadWholeObjectAsync(any(), any(), any(), any());
        verify(raw, never()).abortMultipartUpload(any(), any(), any(), any(), any(), any());
        assertEquals(2500, metadata.getSize());
    }

    /**
     * 验证整倍数的末片是满片，且全部进入合并清单。
     */
    @Test
    public void exactMultipleEndsWithFullTailPart() throws Exception {
        CustomMinioClient raw = client(2048);
        stubCompletedParts(raw);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[2048], 0, 2048);
        uploader.finish();
        ArgumentCaptor<byte[]> bodies = ArgumentCaptor.forClass(byte[].class);
        verify(raw, times(2)).uploadPartBytesAsync(eq("bucket"), eq("file.bin"), bodies.capture(), eq("upload-1"), anyInt());
        assertEquals(Arrays.asList(1024, 1024), lengths(bodies.getAllValues()));
        verify(raw).mergeMultipartUpload(eq("bucket"), isNull(), eq("file.bin"), eq("upload-1"), any(Part[].class), isNull(), isNull());
    }

    /**
     * 验证在途分片达到上限时写入线程等待，最早分片完成后才继续发送。
     */
    @Test
    public void inFlightLimitThrottlesWriter() throws Exception {
        CustomMinioClient raw = client(2048);
        CompletableFuture<UploadPartResponse> first = new CompletableFuture<>();
        when(raw.uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), eq(1)))
                .thenReturn(first);
        when(raw.uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), eq(2)))
                .thenAnswer(invocation -> CompletableFuture.completedFuture(part("etag-2")));
        OssStreamUploader uploader = uploader(raw, 1);
        CountDownLatch firstSubmitted = new CountDownLatch(1);
        when(raw.initMultiPartUpload(anyString(), isNull(), anyString(), any(Multimap.class), isNull()))
                .thenAnswer(invocation -> {
                    firstSubmitted.countDown();
                    return "upload-1";
                });
        AtomicReference<OssMetadata> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread writer = new Thread(() -> {
            try {
                uploader.write(new byte[2048], 0, 2048);
                result.set(uploader.finish());
            } catch (Throwable t) {
                failure.set(t);
            }
        });
        writer.start();
        // 末片只有在最早分片完成后才会提交，此前写入线程被在途上限阻塞。
        assertTrue(firstSubmitted.await(5, TimeUnit.SECONDS));
        Thread.sleep(300);
        verify(raw, times(1)).uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), anyInt());
        first.complete(part("etag-1"));
        writer.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(writer.isAlive());
        assertNull(failure.get());
        verify(raw, times(2)).uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), anyInt());
        verify(raw).mergeMultipartUpload(eq("bucket"), isNull(), eq("file.bin"), eq("upload-1"), any(Part[].class), isNull(), isNull());
        assertNotNull(result.get());
    }

    /**
     * 验证分片失败时中止上传、抛出 OSS 异常并释放句柄，之后不再接受写入。
     */
    @Test
    public void partFailureAbortsAndReleases() throws Exception {
        CustomMinioClient raw = client(0);
        CompletableFuture<UploadPartResponse> failing = new CompletableFuture<>();
        failing.completeExceptionally(new RuntimeException("boom"));
        when(raw.uploadPartBytesAsync(anyString(), anyString(), any(byte[].class), anyString(), eq(1)))
                .thenReturn(failing);
        OssStreamUploader uploader = uploader(raw, 1);
        uploader.write(new byte[2048], 0, 2048);
        assertThrows(OssException.class, uploader::finish);
        verify(raw).abortMultipartUpload(eq("bucket"), isNull(), eq("file.bin"), eq("upload-1"), isNull(), isNull());
        verify(raw, never()).mergeMultipartUpload(any(), any(), any(), any(), any(), any(), any());
        assertThrows(IllegalStateException.class, () -> uploader.write(new byte[1], 0, 1));
        uploader.close();
        verify(raw, times(1)).abortMultipartUpload(any(), any(), any(), any(), any(), any());
    }

    /**
     * 验证未完成即关闭时中止分片上传，不留下半成品。
     */
    @Test
    public void closeWithoutFinishAbortsMultipart() throws Exception {
        CustomMinioClient raw = client(2048);
        stubCompletedParts(raw);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[2048], 0, 2048);
        uploader.close();
        verify(raw).abortMultipartUpload(eq("bucket"), isNull(), eq("file.bin"), eq("upload-1"), isNull(), isNull());
        verify(raw, never()).mergeMultipartUpload(any(), any(), any(), any(), any(), any(), any());
        uploader.close();
        verify(raw, times(1)).abortMultipartUpload(any(), any(), any(), any(), any(), any());
    }

    /**
     * 验证回读大小与写入字节数不一致时失败。
     */
    @Test
    public void readbackSizeMismatchFails() throws Exception {
        CustomMinioClient raw = client(999);
        OssStreamUploader uploader = uploader(raw, 2);
        uploader.write(new byte[10], 0, 10);
        assertThrows(OssException.class, uploader::finish);
    }

    /**
     * 验证执行器入口约束分片大小在供应商允许区间内。
     */
    @Test
    public void executorRejectsPartSizeOutsideProviderRange() throws Exception {
        MinioExecutor executor = executor(client(0));
        assertTrue(executor.supportsStreamUpload());
        assertThrows(
                IllegalArgumentException.class,
                () -> executor.openStreamUpload("bucket", "file.bin", "text/plain", 1024));
        assertThrows(
                IllegalArgumentException.class,
                () -> executor.openStreamUpload("bucket", "file.bin", "text/plain", 6L * 1024 * 1024 * 1024));
        OssStreamUploader uploader = executor.openStreamUpload("bucket", "file.bin", null, 5L * 1024 * 1024);
        assertNotNull(uploader);
        uploader.close();
    }
}
