package com.housedesign.common;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * AI 提示词加载器：提示词以 Markdown 外置在 classpath:prompts/ 下，便于审阅、评审与调优，不再写死在代码里。
 *
 * 每个文件在 JVM 内只读一次并缓存到内存（ConcurrentHashMap），后续调用纯内存取用、不产生磁盘 IO；
 * 提示词随工程打包进 jar，修改文案需重新构建发版。
 * 文件缺失或内容为空视为配置错误直接抛 IllegalStateException，不做兜底文案，避免静默使用错误提示词。
 */
@Component
@Slf4j
public class PromptLoader {

    /** classpath 下的提示词目录 */
    private static final String BASE_DIR = "prompts/";

    /** 文件名 → 提示词全文缓存；读取失败抛异常且不写入缓存 */
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /**
     * 读取提示词全文：首次调用读 classpath 文件，之后命中内存缓存。
     *
     * @param fileName prompts 目录下的文件名，如 chat-system.md
     * @return 去除首尾空白的提示词全文
     * @throws IllegalStateException 首次读取时文件缺失、不可读或内容为空则抛出，且不缓存失败结果
     */
    public String load(String fileName) {
        return cache.computeIfAbsent(fileName, this::readFromClasspath);
    }

    /**
     * 从 classpath 读取并去除提示词首尾空白；空内容或读取失败均视为配置错误。
     * 本方法仅在缓存未命中时由 {@link #load(String)} 调用，失败结果不会进入缓存。
     *
     * @param fileName prompts 目录下的提示词文件名
     * @return 非空的提示词全文
     * @throws IllegalStateException 文件缺失、不可读或内容为空时抛出
     */
    private String readFromClasspath(String fileName) {
        ClassPathResource resource = new ClassPathResource(BASE_DIR + fileName);
        try (InputStream in = resource.getInputStream()) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            if (content.isEmpty()) {
                throw new IllegalStateException("AI 提示词文件内容为空：" + BASE_DIR + fileName);
            }
            log.info("AI 提示词已加载并缓存：{}{}，共 {} 字符", BASE_DIR, fileName, content.length());
            return content;
        } catch (IOException e) {
            throw new IllegalStateException("AI 提示词文件缺失或不可读：" + BASE_DIR + fileName, e);
        }
    }
}
