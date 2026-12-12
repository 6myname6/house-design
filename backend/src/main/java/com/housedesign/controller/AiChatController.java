package com.housedesign.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.AI.AiChatService;
import com.housedesign.Utils.Result;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.request.AiChatRequest;
import com.housedesign.dto.response.AiChatMemoryResponse;

import dev.langchain4j.data.message.ImageContent;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.net.URI;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * AI 对话接口：统一处理纯文本、图文和纯图提问，并维护会话记忆。
 * 图片地址仅允许使用本系统 COS 公网基址，避免模型服务被用于访问不可信地址。
 */
@RequestMapping("/api/ai")
@RestController
@RequiredArgsConstructor
@Slf4j
public class AiChatController {

    /** AI 对话业务服务，负责会话记忆、消息组装与模型调用。 */
    private final AiChatService aiChatService;

    /** 本系统图片唯一可信基址（COS 公网域名），用于多模态图片 URL 白名单（SSRF 防护）。 */
    @Value("${app.storage.cos.public-base-url}")
    private String cosPublicBaseUrl;

    /**
     * 发起 AI 对话；问题与图片不能同时为空，图片会先经过 COS 地址白名单校验。
     *
     * @param aiChatRequest 包含会话 ID、文本问题及图片 URL 列表的请求参数
     * @return AI 回复及当前会话记忆信息
     */
    @PostMapping("/chat")
    public Result<AiChatMemoryResponse> aiChat(@RequestBody @Valid AiChatRequest aiChatRequest) {

        if ((aiChatRequest.getQuestion() == null || aiChatRequest.getQuestion().isBlank())
                && (aiChatRequest.getImages() == null || aiChatRequest.getImages().isEmpty())) {
            log.warn("输入为空");
            throw new BusinessException(400, "输入不能为空！");
        }

        // 图片 URL 白名单转换；纯文本为空列表。纯图场景由 Service 补默认提问
        List<ImageContent> imageContents = aiChatRequest.getImages() == null ? List.of()
                : aiChatRequest.getImages().stream()
                        .map(this::toImageContent)
                        .toList();

        log.info("AI 对话请求：question={}，images={}",
                aiChatRequest.getQuestion(),
                imageContents.size());
        return Result.success(aiChatService.chat(
                aiChatRequest.getConversationId(),
                aiChatRequest.getQuestion(),
                imageContents));
    }

    /**
     * 把已上传图片的可信 URL 转成多模态消息。
     *
     * 白名单策略（SSRF 防护）：图片已统一持久化到 COS，只接受本系统 COS 公网基址，
     * 由模型厂商服务器自行下载；其他域名一律拒绝，防止借模型服务器探测任意外网/内网地址。
     *
     * @param url 待转换的图片公网 URL
     * @return 可供多模态消息使用的图片内容
     * @throws BusinessException URL 为空或不属于可信 COS 基址时抛出 400 业务异常
     */
    private ImageContent toImageContent(String url) {
        // 1.空值防御
        if (url == null || url.isBlank()) {
            throw new BusinessException(400, "图片地址不能为空");
        }
        // 2.COS 公网地址：直接交给模型，由模型厂商服务器自行下载
        if (url.startsWith(cosPublicBaseUrl + "/")) {
            return ImageContent.from(URI.create(url));
        }
        // 3.非可信基址：拒绝
        throw new BusinessException(400, "仅允许使用已上传的图片地址");
    }

}
