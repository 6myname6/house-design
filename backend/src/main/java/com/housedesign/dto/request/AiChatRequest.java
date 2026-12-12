package com.housedesign.dto.request;

import java.util.List;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * AI 对话请求参数，支持纯文本、纯图片或图文混合输入。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class AiChatRequest {

    /** 会话标识，可空；首次对话为空，后续传入以延续同一会话，最长 64 字符 */
    @Size(max = 64, message = "会话标识非法")
    private String conversationId;

    /** 用户问题，可空；最长 2000 字符，与 images 不能同时为空 */
    @Size(max = 2000, message = "输入问题不能超过2000字")
    private String question;

    /** 用户上传的图片 URL 列表，可空；最多 4 张，与 question 不能同时为空 */
    @Size(max = 4, message = "最多上传4张图片")
    private List<String> images;
}
