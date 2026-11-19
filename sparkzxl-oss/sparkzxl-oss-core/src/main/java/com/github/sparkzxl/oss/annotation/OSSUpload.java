package com.github.sparkzxl.oss.annotation;

import com.github.sparkzxl.oss.listener.OssOperationScopeUploadListener;
import com.github.sparkzxl.oss.listener.UploadListener;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * description: OSSUpload 注解
 *
 * <p>默认监听器为显式操作域自动建域实现：方法进入时按默认客户端建立域，
 * 方法结束后关闭，存量宿主无需逐仓改造。</p>
 *
 * @author zhouxinlei
 * @since 2022-09-27 09:26:10
 */
@Target({ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface OSSUpload {

    /**
     * 是否启用OSS文件上传
     *
     * @return 是否启用
     */
    boolean enabled() default true;

    /**
     * 上传监听
     *
     * @return Class<? extends UploadStrategy>
     */
    Class<? extends UploadListener> listener() default OssOperationScopeUploadListener.class;

}
