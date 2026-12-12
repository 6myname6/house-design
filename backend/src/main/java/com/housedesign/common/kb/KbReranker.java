package com.housedesign.common.kb;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import com.fasterxml.jackson.databind.JsonNode;

import lombok.extern.slf4j.Slf4j;

/**
 * 知识库重排器：KbReranker
 * 包含Rerank模型的调用，用于对搜索召回的候选文档进行重排
 */
@Slf4j
@Component
public class KbReranker {
    /** 百炼文本重排接口路径，拼接到配置的兼容服务根地址之后 */
    private static final String RERANK_PATH = "/services/rerank/text-rerank/text-rerank";
    /** 已设置重排服务根地址的响应式 HTTP 客户端 */
    private final WebClient webClient;
    /** 百炼 API Key，调用时以 Bearer Token 放入 Authorization 请求头 */
    private final String apiKey;
    /** 重排模型名，默认 gte-rerank-v2 */
    private final String model;
    /** 单次重排请求的阻塞等待超时时间（秒） */
    private final int timeoutSeconds;

    /**
     * 重排结果：候选在原文档列表中的下标及相关度分数。
     *
     * @param index 候选文档在输入 documents 列表中的从 0 开始下标
     * @param score 模型给出的相关度分数，当前实现仅接受非负值
     */
    public record Result(int index, double score) {
    }

    /**
     * 创建重排器并初始化 WebClient、模型和超时配置。
     *
     * @param builder Spring 提供的 WebClient 构建器
     * @param baseUrl 重排服务根地址
     * @param apiKey 百炼 API Key
     * @param model 重排模型名
     * @param timeoutSeconds 请求超时秒数
     */
    public KbReranker(WebClient.Builder builder,
            @Value("${app.rag.rerank.base-url}") String baseUrl,
            @Value("${app.rag.rerank.api-key}") String apiKey,
            @Value("${app.rag.rerank.model:gte-rerank-v2}") String model,
            @Value("${app.rag.rerank.timeout-seconds:10}") int timeoutSeconds) {
        this.webClient = builder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
        this.model = model;
        this.timeoutSeconds = timeoutSeconds;
    }

    /**
     * 调用重排模型对搜索召回的候选文档打分，并按上游返回顺序给出结果。
     * 空候选直接返回空列表；响应结构异常、网络错误、超时或解析失败时记录警告并返回空列表，
     * 由调用方降级为纯向量检索。无效下标和负分条目会被过滤。
     *
     * @param query     查询文本
     * @param documents 候选文档列表，顺序决定返回结果中的 index
     * @return 有效的候选下标与相关度分数列表；失败或无候选时为空列表
     */
    public List<Result> rerank(String query, List<String> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        try {
            JsonNode root = webClient.post().uri(RERANK_PATH)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(Map.of(
                            "model", model,
                            "input", Map.of("query", query, "documents", documents),
                            "parameters", Map.of("return_documents", false, "top_n", documents.size())))
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .block(Duration.ofSeconds(timeoutSeconds));
            JsonNode results = root.path("output").path("results");
            if (!results.isArray()) {
                log.warn("Rerank响应缺少output.results");
                return List.of();
            }
            List<Result> ranked = new ArrayList<>(results.size());
            for (JsonNode item : results) {
                int index = item.path("index").asInt(-1);
                double score = item.path("relevance_score").asDouble(-1);
                if (index >= 0 && index < documents.size() && score >= 0) {
                    ranked.add(new Result(index, score));
                }
            }
            return ranked;
        } catch (Exception e) {
            log.warn("Rerank调用失败，降级为纯向量检索", e);
            return List.of();
        }
    }
}
