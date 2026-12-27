package com.dzc.expressagent.express.template;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

/** 快递小助系统提示词模板：以静态资源为唯一权威，装配类只负责传入资源路径。 */
public final class ExpressPromptTemplate {

    private ExpressPromptTemplate() {
    }

    /** 按资源路径读取快递小助系统提示词。 */
    public static String systemPrompt(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new UncheckedIOException("读取快递小助人设失败：" + path, exception);
        }
    }
}
