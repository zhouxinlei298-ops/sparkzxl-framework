package com.github.sparkzxl.oss.annotation;

import static org.junit.Assert.assertEquals;

import com.github.sparkzxl.oss.listener.OssOperationScopeUploadListener;
import org.junit.Test;

/**
 * 锁定 {@code @OSSUpload} 默认监听器契约：裸注解默认走显式操作域自动建域。
 *
 * @author zhouxinlei
 * @since 2026-11-19
 */
public class OSSUploadAnnotationContractTest {

    @Test
    public void defaultListenerBuildsOperationScope() throws Exception {
        assertEquals(
                OssOperationScopeUploadListener.class,
                OSSUpload.class.getMethod("listener").getDefaultValue());
    }
}
