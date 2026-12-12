package com.housedesign.Service.AI;

import java.util.List;

import com.housedesign.dto.response.AiChatMemoryResponse;

import dev.langchain4j.data.message.ImageContent;

/**
 * AI 对话服务，支持纯文本、图文混合和纯图片提问。
 *
 * <p>会话历史存储于 Redis，以用户 ID 和会话 ID 共同隔离；
 * 模型调用成功后才写入本轮用户消息和 AI 回复。</p>
 */
public interface AiChatService {
    /**
     * 统一对话入口：纯文本、图文和纯图共用一条处理路径。
     *
     * <p>空会话 ID 会自动生成，非空会话 ID 必须为 UUID；文本问题可触发知识库检索，
     * 检索失败时降级为普通对话。历史消息裁剪到固定窗口，模型调用失败不会污染会话记忆。</p>
     *
     * @param conversationId 会话 ID，可为空；非空时必须是合法 UUID
     * @param question 用户问题，纯图场景可为空并使用默认提问
     * @param imageContents 用户上传的图片内容，可为空或空列表
     * @return 会话 ID、AI 回复及本轮知识库引用列表
     */
    AiChatMemoryResponse chat(String conversationId, String question, List<ImageContent> imageContents);

}
