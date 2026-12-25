package com.dzc.webagent.util;

import lombok.experimental.UtilityClass;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * classpath 资源落盘工具：把打包进 jar 的母版文件（如人设 AGENTS.md）初始化到数据目录，只在首次启动生效。
 */
@UtilityClass
public class ClasspathSeeds {

    private static final Logger log = LoggerFactory.getLogger(ClasspathSeeds.class);

    /**
     * 把 classpathLocation 指向的资源落盘为 targetDir/fileName。
     * 目标已存在则不动（运行时改动优先）；classpath 缺资源只 warn 不抛，缺省语义由调用方决定；
     * 落盘失败抛 IllegalStateException 让启动失败。
     */
    public static void seedIfAbsent(Path targetDir, String fileName, String classpathLocation) {
        Path target = targetDir.resolve(fileName);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream in = ClasspathSeeds.class.getResourceAsStream(classpathLocation)) {
            if (in == null) {
                log.warn("classpath 缺少 {}，跳过初始化 {}", classpathLocation, target);
                return;
            }
            Files.createDirectories(targetDir);
            Files.copy(in, target);
            log.info("已从 classpath 母版初始化：{}", target);
        } catch (IOException e) {
            throw new IllegalStateException("初始化 " + target + " 失败（母版：" + classpathLocation + "）", e);
        }
    }
}
