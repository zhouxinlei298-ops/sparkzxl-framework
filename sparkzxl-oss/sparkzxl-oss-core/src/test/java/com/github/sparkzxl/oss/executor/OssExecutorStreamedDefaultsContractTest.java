package com.github.sparkzxl.oss.executor;

import org.junit.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;

/**
 * OssExecutor 服务端中转流式方法默认契约测试：未实现的供应商默认拒绝。
 *
 * @author zhouxinlei
 * @since 2026-12-12
 */
public class OssExecutorStreamedDefaultsContractTest {

    /**
     * 验证未实现供应商的三类流式入口默认拒绝，不静默降级。
     */
    @Test
    public void streamedMethodsDefaultToUnsupported() {
        OssExecutor executor = mock(OssExecutor.class, Mockito.CALLS_REAL_METHODS);
        try {
            executor.createMultipartUpload("bucket", "object", "text/plain");
            fail("createMultipartUpload should default to unsupported");
        } catch (UnsupportedOperationException expected) {
            // 预期默认拒绝
        }
        try {
            executor.uploadPart(
                    "bucket", "object", "upload-1", 1, new ByteArrayInputStream(new byte[0]), 0L);
            fail("uploadPart should default to unsupported");
        } catch (UnsupportedOperationException expected) {
            // 预期默认拒绝
        }
        try {
            executor.putObject(
                    "bucket", "object", new ByteArrayInputStream(new byte[0]), 0L, "text/plain");
            fail("putObject should default to unsupported");
        } catch (UnsupportedOperationException expected) {
            // 预期默认拒绝
        }
    }
}
