package com.housedesign.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 发送私信请求体：仅包含纯文本消息内容。
 */
@Data
public class SendMessageRequest {

    /** 消息内容，纯文本；必填，去除首尾空白后 1–500 字 */
    @NotBlank(message = "消息内容不能为空")
    @Size(max = 500, message = "消息内容不能超过500字")
    private String content;
}
