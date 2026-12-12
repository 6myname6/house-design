package com.housedesign.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.KbSearchService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.request.KbSearchRequest;
import com.housedesign.dto.response.KbSearchResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 知识库检索接口：接收查询条件并返回匹配的知识库内容。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/kb")
public class KbSearchController {

    /** 知识库检索服务，负责查询解析、向量检索与结果组装。 */
    private final KbSearchService kbSearchService;

    /**
     * 执行知识库检索。
     *
     * @param request 包含查询文本及检索范围、数量等条件的请求参数
     * @return 命中的知识库检索结果
     */
    @PostMapping("/search")
    public Result<KbSearchResponse> search(@RequestBody @Valid KbSearchRequest request) {
        return Result.success(kbSearchService.search(request));
    }

}
