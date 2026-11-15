package com.github.sparkzxl.core.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * fastjson 回流守卫（057）。
 *
 * <p>sparkzxl 第一方代码禁止依赖 com.alibaba.fastjson：fastjson 终态定位是「仅供 JustAuth 1.16.7 的
 * 被隔离传递依赖 + BOM 钉版」，JSON 一律走 Jackson（{@code JsonUtils.getJson()} 默认 JacksonImpl）。
 * 057 M3 已删除 {@code json/impl/fastjson} 实现包与全部散点用法，规则无豁免。</p>
 *
 * @author zhouxinlei
 * @since 2026-11-15
 */
@AnalyzeClasses(packages = "com.github.sparkzxl", importOptions = ImportOption.DoNotIncludeTests.class)
public class NoFastjsonDependencyArchitectureTest {

    @ArchTest
    static final ArchRule productionCodeMustNotDependOnFastjson =
            noClasses().that().resideInAPackage("com.github.sparkzxl..")
                    .should().dependOnClassesThat()
                    .resideInAPackage("com.alibaba.fastjson..")
                    .because("fastjson 仅允许经 JustAuth 传递依赖存在（057 依赖隔离）；"
                            + "第一方代码一律使用 Jackson，防止 1.x 停更引擎回流");
}
