package com.housedesign.dto.request;

import java.util.List;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 发布装修圈子帖子的请求参数：文字与图片至少填写一项。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
public class PostRequest {
    /** 帖子正文，可空；最长 2000 字符，与 images 至少填写一项 */
    @Size(max = 2000, message = "内容不能超过2000字")
    private String content;

    /** 帖子图片 URL 列表，可空；最多 9 张，与 content 至少填写一项 */
    @Size(max = 9, message = "最多上传9张照片")
    private List<String> images;
}
