package com.github.sparkzxl.oss.context;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.entity.OssMetadata;
import com.github.sparkzxl.oss.entity.OssPushObjectResponse;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.executor.OssExecutor;
import com.github.sparkzxl.oss.executor.OssExecutorFactoryContext;
import com.github.sparkzxl.oss.executor.OssStreamUploader;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.operation.OssOperationContextManager;
import com.github.sparkzxl.oss.operation.OssOperationContextScope;
import com.github.sparkzxl.oss.operation.OssOperationHandle;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.properties.OssProperties;
import com.github.sparkzxl.oss.provider.OssConfigProvider;
import com.github.sparkzxl.oss.support.OssErrorCode;
import com.github.sparkzxl.oss.support.OssException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证流式上传编排：字节直达写入句柄、回调失败时释放句柄、操作句柄的写权限与前缀约束。
 *
 * @author zhouxinlei
 * @since 2026-12-01
 * @see FileUploadContext
 */
public class FileUploadContextUploadStreamTest {

    private static final long DEFAULT_PART_SIZE = 8L * 1024 * 1024;

    /**
     * 记录写入字节的流式写入句柄。
     *
     * @author zhouxinlei
     * @since 2026-12-01
     */
    private static class RecordingUploader implements OssStreamUploader {

        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        volatile boolean finished;

        volatile boolean closed;

        /**
         * {@inheritDoc}
         */
        @Override
        public void write(byte[] bytes, int offset, int length) {
            this.bytes.write(bytes, offset, length);
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public OssMetadata finish() {
            finished = true;
            OssMetadata metadata = new OssMetadata();
            metadata.setSize(this.bytes.size());
            metadata.setContentType("detected/type");
            metadata.setEtag("etag");
            return metadata;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public void close() {
            closed = true;
        }
    }

    /**
     * 返回代理执行器并记录流式句柄打开参数的测试工厂。
     *
     * @author zhouxinlei
     * @since 2026-12-01
     */
    private static class StreamingFactory extends OssExecutorFactoryContext {

        final AtomicReference<String> opened = new AtomicReference<>();

        final RecordingUploader uploader = new RecordingUploader();

        StreamingFactory(Configuration c) {
            super(new SingleProvider(c), null);
        }

        @Override
        protected OssExecutor buildExecutor(Configuration c) {
            return (OssExecutor)
                    Proxy.newProxyInstance(
                            OssExecutor.class.getClassLoader(),
                            new Class<?>[] {OssExecutor.class},
                            (proxy, method, args) -> {
                                String name = method.getName();
                                if (name.equals("shutdown")) {
                                    return null;
                                }
                                if (name.equals("obtainConfigInfo")) {
                                    return c;
                                }
                                if (name.equals("getObjectUrl")) {
                                    return "https://storage.example/" + args[0] + "/" + args[1];
                                }
                                if (name.equals("openStreamUpload")) {
                                    opened.set(args[0] + "|" + args[1] + "|" + args[2] + "|" + args[3]);
                                    return uploader;
                                }
                                return null;
                            });
        }
    }

    /**
     * 只返回单一登记配置的测试提供器。
     *
     * @author zhouxinlei
     * @since 2026-12-01
     */
    private static class SingleProvider implements OssConfigProvider {

        final Configuration configuration;

        SingleProvider(Configuration configuration) {
            this.configuration = configuration;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public Configuration load(String clientId) {
            return configuration.getClientId().equals(clientId) ? configuration : null;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public List<Configuration> loadConfigurationList() {
            List<Configuration> configurations = new ArrayList<>();
            configurations.add(configuration);
            return configurations;
        }
    }

    private static Configuration config() {
        Configuration c = new Configuration();
        c.setClientId("client-a");
        c.setClientType("minio");
        c.setEndpoint("https://storage.example");
        c.setBucketName("bucket");
        c.setAccessKey("test-access");
        c.setSecretKey("test-secret");
        c.setRevision(1);
        c.setObjectPrefix("allowed/");
        return c;
    }

    private static FileUploadContext context(StreamingFactory factory, Configuration c)
            throws Exception {
        OssProperties properties = new OssProperties();
        properties.setRegister(RegisterMode.YAML);
        properties.setConfigs(Collections.singletonList(c));
        OssTemplate template = new OssTemplate();
        template.setOssProperties(properties);
        template.setOssExecutorFactoryContext(factory);
        FileUploadContext context = new FileUploadContext(new OssDefaultClientResolver(properties));
        set(context, "ossTemplate", template);
        set(context, "environment", "dev");
        return context;
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Before
    public void bindTenant() {
        RequestLocalContextHolder.setTenantId("tenant-1");
    }

    @After
    public void unbind() {
        RequestLocalContextHolder.remove();
    }

    /**
     * 验证字节经喂数回调直达写入句柄，响应取回读元信息与固定对象位置，临时域用后关闭。
     */
    @Test
    public void streamsBytesAndReturnsReadbackMetadata() throws Exception {
        Configuration c = config();
        StreamingFactory factory = new StreamingFactory(c);
        FileUploadContext context = context(factory, c);
        OssPushObjectResponse response =
                context.uploadStream(
                        "report.pdf",
                        "application/pdf",
                        uploader ->
                                uploader.write("hello".getBytes(StandardCharsets.US_ASCII), 0, 5));
        assertTrue(factory.uploader.finished);
        assertEquals("hello", factory.uploader.bytes.toString("US-ASCII"));
        assertEquals("bucket", response.getBucketName());
        assertTrue(response.getObjectName().startsWith("allowed/dev/tenant-1/"));
        assertTrue(response.getObjectName().endsWith(".pdf"));
        assertEquals(
                "bucket|" + response.getObjectName() + "|application/pdf|" + DEFAULT_PART_SIZE,
                factory.opened.get());
        assertEquals(5, response.getSize());
        assertEquals("detected/type", response.getContentType());
        assertEquals("etag", response.getEtag());
        assertEquals("https://storage.example/bucket/" + response.getObjectName(), response.getUrl());
        assertEquals(
                response.getObjectName().substring(response.getObjectName().lastIndexOf('/') + 1),
                response.getFileName());
        assertThrows(IllegalStateException.class, OssOperationContextManager::requiredHandle);
    }

    /**
     * 验证自定义分片大小原样传给执行器。
     */
    @Test
    public void forwardsCustomPartSize() throws Exception {
        Configuration c = config();
        StreamingFactory factory = new StreamingFactory(c);
        context(factory, c).uploadStream("a.txt", "text/plain", 16L * 1024 * 1024, uploader -> {});
        assertTrue(factory.opened.get().endsWith("|16777216"));
    }

    /**
     * 验证喂数回调读取失败时句柄被释放并转为 OSS 异常。
     */
    @Test
    public void feederFailureReleasesUploaderAndRaisesOssException() throws Exception {
        Configuration c = config();
        StreamingFactory factory = new StreamingFactory(c);
        FileUploadContext context = context(factory, c);
        OssException error =
                assertThrows(
                        OssException.class,
                        () ->
                                context.uploadStream(
                                        "report.pdf",
                                        "application/pdf",
                                        uploader -> {
                                            throw new IOException("client aborted");
                                        }));
        assertEquals(OssErrorCode.PUT_OBJECT_ERROR.getErrorCode(), error.getErrorCode());
        assertFalse(factory.uploader.finished);
        assertTrue(factory.uploader.closed);
    }

    /**
     * 验证操作句柄只在固定 Bucket 与允许前缀内打开流式写入。
     */
    @Test
    public void handleConstrainsBucketAndPrefix() {
        StreamingFactory factory = new StreamingFactory(config());
        try (OssOperationContextScope scope = OssOperationContextManager.open(factory, "client-a")) {
            OssOperationHandle handle = scope.getHandle();
            assertSame(
                    factory.uploader,
                    handle.openStreamUpload(
                            "allowed/stream.bin", "application/octet-stream", DEFAULT_PART_SIZE));
            assertEquals(
                    "bucket|allowed/stream.bin|application/octet-stream|" + DEFAULT_PART_SIZE,
                    factory.opened.get());
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            handle.openStreamUpload(
                                    "other/stream.bin", "application/octet-stream", DEFAULT_PART_SIZE));
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            handle.openStreamUpload(
                                    "allowed/../stream.bin",
                                    "application/octet-stream",
                                    DEFAULT_PART_SIZE));
        }
        factory.destroy();
    }

    /**
     * 验证只读目标拒绝流式写入，且不会触达执行器。
     */
    @Test
    public void handleRejectsStreamingWhenWritesDisabled() {
        Configuration c = config();
        c.setWriteEnabled(false);
        StreamingFactory factory = new StreamingFactory(c);
        try (OssOperationContextScope scope = OssOperationContextManager.open(factory, "client-a")) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            scope.getHandle()
                                    .openStreamUpload(
                                            "allowed/stream.bin",
                                            "application/octet-stream",
                                            DEFAULT_PART_SIZE));
        }
        factory.destroy();
        assertNull(factory.opened.get());
    }
}
