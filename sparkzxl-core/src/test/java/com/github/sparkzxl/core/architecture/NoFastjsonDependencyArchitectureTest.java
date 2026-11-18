package com.github.sparkzxl.core.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * fastjson 回流守卫（057）。
 *
 * <p>sparkzxl 基座层禁新增 fastjson 依赖：057 裁决（2026-11-15）框架层保留存量 fastjson
 * （下游引用面广 + 信创验证期不宜动基座），{@code json/impl/fastjson} 实现包与 JsonUtils
 * fallback 分支为**终态保留**，本守卫仅防存量之外新增回流；业务仓（spark-iam /
 * spark-iam-server / spark-data-protection）的 import 清零由各自仓守卫保障。</p>
 *
 * <p>扫描范围为本模块 classpath 上的 {@code com.github.sparkzxl..}；gateway-plugin / log /
 * feign / sms 等兄弟模块不在本守卫覆盖面（各自模块无测试基础设施，以全仓 grep 作为验收门）。</p>
 *
 * @author zhouxinlei
 * @since 2026-11-15
 */
@AnalyzeClasses(packages = "com.github.sparkzxl", importOptions = ImportOption.DoNotIncludeTests.class)
public class NoFastjsonDependencyArchitectureTest {

    @ArchTest
    static final ArchRule productionCodeMustNotDependOnFastjson =
            noClasses().that().resideInAPackage("com.github.sparkzxl..")
                    .and().resideOutsideOfPackage("com.github.sparkzxl.core.json.impl.fastjson..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.alibaba.fastjson..")
                    .because("框架层 fastjson 实现包为终态保留（057 裁决，下游兼容 + 信创验证期）；"
                            + "禁止新增 fastjson 依赖回流");
}
