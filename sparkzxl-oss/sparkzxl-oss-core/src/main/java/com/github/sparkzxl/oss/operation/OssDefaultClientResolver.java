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
 * <p>解析顺序：当前租户匹配「clientId 与租户同名」的配置优先；未命中时取显式
 * 配置 {@code oss.default-client-id}；再按 YAML configs 第一个 client-id 兜底
 * （保留多客户端免显式配置的既有约定）；最后回退当前租户；全部缺失时失败关闭。
 * 解析器仅在 {@code oss.enabled=true} 时装配，开关关闭后整个 OSS 组件不生效。</p>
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
        String tenantId = RequestLocalContextHolder.getTenantId();
        if (ossProperties.getRegister() == RegisterMode.YAML) {
            String matched = matchTenantClientId(ossProperties.getConfigs(), tenantId);
            if (StringUtils.isNotBlank(matched)) {
                return matched;
            }
        }
        String configured = ossProperties.getDefaultClientId();
        if (StringUtils.isNotBlank(configured)) {
            return configured;
        }
        if (ossProperties.getRegister() == RegisterMode.YAML) {
            String first = firstYamlClientId(ossProperties.getConfigs());
            if (StringUtils.isNotBlank(first)) {
                return first;
            }
        }
        if (StringUtils.isNotBlank(tenantId)) {
            return tenantId;
        }
        throw new IllegalStateException(
                "无法解析默认 OSS 客户端：未配置 oss.default-client-id，且当前线程无租户上下文"
                        + "（clientId 与租户同名的宿主必须在请求上下文内访问 OSS）");
    }

    /**
     * 从 YAML 注册的客户端中查找与当前租户同名的配置。
     *
     * @param configs 已注册的客户端配置
     * @param tenantId 当前租户标识，允许为空
     * @return 与租户同名的客户端标识；未命中时返回 null
     */
    private String matchTenantClientId(List<Configuration> configs, String tenantId) {
        if (configs == null || configs.isEmpty() || StringUtils.isBlank(tenantId)) {
            return null;
        }
        for (Configuration config : configs) {
            if (config != null && tenantId.equals(config.getClientId())) {
                return config.getClientId();
            }
        }
        return null;
    }

    /**
     * 取 YAML 注册的第一个客户端标识，作为未配置默认客户端时的兜底。
     *
     * @param configs 已注册的客户端配置
     * @return 首个客户端标识；无可用配置时返回 null
     */
    private String firstYamlClientId(List<Configuration> configs) {
        if (configs == null || configs.isEmpty()) {
            return null;
        }
        Configuration first = configs.get(0);
        String clientId = first == null ? null : first.getClientId();
        return StringUtils.isNotBlank(clientId) ? clientId : null;
    }
}
