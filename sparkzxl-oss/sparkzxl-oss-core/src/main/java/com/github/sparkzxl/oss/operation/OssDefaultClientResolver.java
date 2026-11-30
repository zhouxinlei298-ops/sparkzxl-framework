package com.github.sparkzxl.oss.operation;

import java.util.List;

import com.github.sparkzxl.core.context.RequestLocalContextHolder;
import com.github.sparkzxl.oss.enums.RegisterMode;
import com.github.sparkzxl.oss.properties.Configuration;
import com.github.sparkzxl.oss.properties.OssProperties;
import org.apache.commons.lang3.StringUtils;

/**
 * 解析宿主默认 OSS 客户端标识，供显式操作域使用。
 *
 * <p>解析顺序：显式配置 {@code oss.default-client-id} 优先；YAML 注册时取 configs
 * 第一个 client-id；否则按宿主「clientId 与租户 id 同名」的部署约定回退当前租户；
 * 全部缺失时失败关闭，避免静默选错存储目标。解析器仅在 {@code oss.enabled=true}
 * 时装配，开关关闭后整个 OSS 组件不生效。</p>
 *
 * @author zhouxinlei
 * @since 2026-11-19
 */
public class OssDefaultClientResolver {

    private final OssProperties ossProperties;

    /**
     * 构造默认客户端解析器；运行期按属性对象实时读取，跟随配置刷新。
     *
     * @param ossProperties OSS 注册属性
     */
    public OssDefaultClientResolver(OssProperties ossProperties) {
        this.ossProperties = ossProperties;
    }

    /**
     * 解析默认 OSS 客户端标识，无法唯一确定时抛出异常。
     *
     * @return 默认客户端标识
     */
    public String requireClientId() {
        String configured = ossProperties.getDefaultClientId();
        if (StringUtils.isNotBlank(configured)) {
            return configured;
        }
        if (ossProperties.getRegister() == RegisterMode.YAML) {
            List<Configuration> configs = ossProperties.getConfigs();
            if (configs != null && !configs.isEmpty()) {
                String clientId = configs.get(0).getClientId();
                if (StringUtils.isNotBlank(clientId)) {
                    return clientId;
                }
            }
        }
        String tenantId = RequestLocalContextHolder.getTenantId();
        if (StringUtils.isNotBlank(tenantId)) {
            return tenantId;
        }
        throw new IllegalStateException(
                "无法解析默认 OSS 客户端：未配置 oss.default-client-id，且当前线程无租户上下文"
                        + "（clientId 与租户同名的宿主必须在请求上下文内访问 OSS）");
    }
}
