package com.dzc.meetingroom.tool;

import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.Option;
import com.github.victools.jsonschema.generator.OptionPreset;
import com.github.victools.jsonschema.generator.SchemaGenerator;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaVersion;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationModule;
import com.github.victools.jsonschema.module.jakarta.validation.JakartaValidationOption;
import com.github.victools.jsonschema.module.swagger2.Swagger2Module;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.RecordComponent;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 将工具输入与输出 record 转成 AgentScope 所需的 JSON Schema。 */
final class ToolSchemas {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Map<Class<? extends Record>, String> SCHEMAS = new ConcurrentHashMap<>();

    private ToolSchemas() {
    }

    static Map<String, Object> of(Class<? extends Record> inputType) {
        // 缓存 JSON，隔离 victools 的 Jackson 2 节点，并让每个工具实例拥有独立的参数树。
        String schema = SCHEMAS.computeIfAbsent(inputType, ToolSchemas::generate);
        return JSON.readValue(schema, new TypeReference<Map<String, Object>>() {});
    }

    private static String generate(Class<? extends Record> inputType) {
        SchemaGeneratorConfigBuilder builder = new SchemaGeneratorConfigBuilder(
                SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .without(Option.SCHEMA_VERSION_INDICATOR)
                .with(new JakartaValidationModule(JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED))
                .with(new Swagger2Module());
        // 保留原工具 required 数组的顺序，包括 slots 内嵌的时间段。
        builder.forTypesInGeneral().withPropertySorter(Comparator.comparingInt(ToolSchemas::componentIndex));
        return new SchemaGenerator(builder.build()).generateSchema(inputType).toString();
    }

    private static int componentIndex(MemberScope<?, ?> member) {
        RecordComponent[] components = member.getRawMember().getDeclaringClass().getRecordComponents();
        if (components != null) {
            for (int i = 0; i < components.length; i++) {
                if (components[i].getName().equals(member.getDeclaredName())) {
                    return i;
                }
            }
        }
        return Integer.MAX_VALUE;
    }
}
