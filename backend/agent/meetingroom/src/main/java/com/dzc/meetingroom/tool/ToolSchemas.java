package com.dzc.meetingroom.tool;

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

import java.util.Map;

/** 将工具输入与输出 record 转成 AgentScope 所需的 JSON Schema。 */
final class ToolSchemas {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private ToolSchemas() {
    }

    static Map<String, Object> of(Class<? extends Record> type) {
        SchemaGeneratorConfigBuilder builder = new SchemaGeneratorConfigBuilder(
                SchemaVersion.DRAFT_2020_12, OptionPreset.PLAIN_JSON)
                .without(Option.SCHEMA_VERSION_INDICATOR)
                .with(new JakartaValidationModule(JakartaValidationOption.NOT_NULLABLE_FIELD_IS_REQUIRED))
                .with(new Swagger2Module());
        // 通过 JSON 隔离 victools 的 Jackson 2 节点与工具使用的 Jackson 3。
        String schema = new SchemaGenerator(builder.build()).generateSchema(type).toString();
        return JSON.readValue(schema, new TypeReference<>() {});
    }
}
