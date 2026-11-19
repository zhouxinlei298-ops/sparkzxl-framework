package com.github.sparkzxl.oss.listener;

import java.util.ArrayDeque;
import java.util.Deque;

import com.github.sparkzxl.oss.OssTemplate;
import com.github.sparkzxl.oss.operation.OssDefaultClientResolver;
import com.github.sparkzxl.oss.operation.OssOperationContextScope;
import org.aopalliance.intercept.MethodInvocation;

/**
 * 在 {@code @OSSUpload} 方法边界自动建立并关闭显式 OSS 操作域。
 *
 * <p>{@link #onListener(MethodInvocation)} 建域、{@link #afterListener(MethodInvocation)}
 * 关域，两者由拦截器在同一线程内配对调用；嵌套调用同一目标时由框架复用在途句柄，
 * 关闭后恢复外层作用域。本监听器是 {@code @OSSUpload} 的默认实现。</p>
 *
 * @author zhouxinlei
 * @since 2026-11-19
 */
public class OssOperationScopeUploadListener implements UploadListener {

    /** 保存当前线程按进入顺序排列的操作域，关闭时后进先出。 */
    private static final ThreadLocal<Deque<OssOperationContextScope>> SCOPES =
            ThreadLocal.withInitial(ArrayDeque::new);

    private final OssTemplate ossTemplate;

    private final OssDefaultClientResolver clientResolver;

    /**
     * 构造操作域监听器。
     *
     * @param ossTemplate OSS 操作模板
     * @param clientResolver 默认客户端标识解析器
     */
    public OssOperationScopeUploadListener(
            OssTemplate ossTemplate, OssDefaultClientResolver clientResolver) {
        this.ossTemplate = ossTemplate;
        this.clientResolver = clientResolver;
    }

    /**
     * 建立当前方法的显式操作域并压入线程栈。
     *
     * @param invocation 方法调用
     */
    @Override
    public void onListener(MethodInvocation invocation) {
        OssOperationContextScope scope = ossTemplate.openOperation(clientResolver.requireClientId());
        SCOPES.get().push(scope);
    }

    /**
     * 关闭当前方法建立的操作域；无配对建域时安全返回。
     *
     * @param invocation 方法调用
     */
    @Override
    public void afterListener(MethodInvocation invocation) {
        Deque<OssOperationContextScope> scopes = SCOPES.get();
        OssOperationContextScope scope = scopes.poll();
        if (scopes.isEmpty()) {
            SCOPES.remove();
        }
        if (scope != null) {
            scope.close();
        }
    }
}
