package com.housedesign.common.kb;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import dev.langchain4j.model.embedding.EmbeddingModel;
import lombok.RequiredArgsConstructor;

/**
 * Pg向量检索：问题向量->余弦topK
 * KbVectorSearcher
 * 
 */
@Component
@RequiredArgsConstructor
public class KbVectorSearcher {
    /** pgvector 专用 JdbcTemplate，按字段名匹配独立数据源对应的 Bean */
    private final JdbcTemplate pgVectorJdbcTemplate;
    /** 将用户问题转换为查询向量的 Embedding 模型 */
    private final EmbeddingModel embeddingModel;

    /**
     * 向量检索候选。
     *
     * @param chunkId 命中的知识分块 ID，对应 MySQL t_kb_chunk 主键
     * @param documentId 分块所属文档 ID
     * @param score 由余弦距离换算的相似度，越接近 1 越相关
     */
    public record Candidate(Long chunkId, Long documentId, double score) {
    }

    /**
     * 调用 Embedding 模型把问题文本转换为向量。
     *
     * @param query 用户检索问题
     * @return 与库中分块向量维度一致的查询向量
     */
    public float[] embedQuery(String query) {
        return embeddingModel.embed(query).content().vector();
    }

    /**
     * 在指定文档范围内按余弦距离升序选取 topK，并换算为相似度。
     * 文档 ID 列表通过动态数量的占位符传入；空范围直接返回空列表。
     *
     * @param vector      问题向量
     * @param documentIds 允许检索的文档 ID 列表
     * @param limit       最多返回的候选条数，作为 SQL LIMIT 参数
     * @return 按余弦相似度从高到低排列的候选列表
     */
    public List<Candidate> topK(float[] vector, List<Long> documentIds, int limit) {
        if (documentIds == null || documentIds.isEmpty()) {
            return List.of();
        }
        // pgvector不支持动态个数参数，文档id用in拼占位符，数量可控
        String placeHolders = String.join(",", Collections.nCopies(documentIds.size(), "?"));

        String sql = """
                select chunk_id ,document_id,1-(embedding<=>cast(? as vector)) as score
                from kb_chunk_vector
                where document_id in(%s)
                order by embedding<=> cast(? as vector)
                limit ?
                """.formatted(placeHolders);

        String literal = KbVectorStore.toLiteral(vector);
        List<Object> args = new ArrayList<>();
        args.add(literal);// 对应占位符 score
        args.addAll(documentIds);// 对应占位符IN
        args.add(literal);// 对应占位符order by
        args.add(limit);// 对应占位符limit
        return pgVectorJdbcTemplate.query(sql, args.toArray(),
                (rs, rowNum) -> new Candidate(rs.getLong("chunk_id"),
                        rs.getLong("document_id"), rs.getDouble("score")));
    }

    /**
     * 关键词候选没有向量分：按chunk_id批量回查余弦，供余弦下限过滤和统一
     * 
     * @param vector   问题向量
     * @param chunkIds 分块id列表
     * @return 分块id -> 余弦相似度
     */
    public Map<Long, Double> scoresByChunkIds(float[] vector, List<Long> chunkIds) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return Map.of();
        }
        String ph = String.join(",", Collections.nCopies(chunkIds.size(), "?"));
        String sql = "select chunk_id,1-(embedding<=>cast(? as vector)) as score " +
                "from kb_chunk_vector where chunk_id in(" + ph + ")";
        String literal = KbVectorStore.toLiteral(vector);
        List<Object> args = new ArrayList<>();
        args.add(literal);
        args.addAll(chunkIds);
        Map<Long, Double> scores = new HashMap<>(chunkIds.size());
        pgVectorJdbcTemplate.query(sql, args.toArray(), (rs) -> {
            scores.put(rs.getLong("chunk_id"), rs.getDouble("score"));
        });
        return scores;

    }

}
