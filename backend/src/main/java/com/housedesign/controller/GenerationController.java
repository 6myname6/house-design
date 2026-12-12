package com.housedesign.controller;

import java.util.List;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.GenerationService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.response.GenerationResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * AI 效果图生成接口：发起生成任务，并提供单个任务、项目维度及当前用户维度的记录查询。
 */
@RequestMapping("/api")
@RestController
@Slf4j
@RequiredArgsConstructor
public class GenerationController {

    /** 生成任务服务，负责任务创建、状态查询和归属校验。 */
    private final GenerationService generationService;

    /**
     * 基于指定项目发起一次效果图生成任务。
     *
     * @param projectId 项目 ID
     * @return 已创建的生成任务信息
     */
    @PostMapping("/projects/{projectId}/generate")
    public Result<GenerationResponse> generateRequest(@PathVariable(value = "projectId") Long projectId) {
        log.info("发起生成，项目id：{}", projectId);
        return Result.success(generationService.generateRequest(projectId));
    }

    /**
     * 查询指定生成任务的最新状态与结果。
     *
     * @param id 生成任务 ID
     * @return 生成任务详情
     */
    @GetMapping("/generations/{id}")
    public Result<GenerationResponse> querySingleTask(@PathVariable(value = "id") Long id) {
        log.info("开始查询单个任务:{}", id);
        return Result.success(generationService.querySingleTask(id));
    }

    /**
     * 查询指定项目下的全部生成记录。
     *
     * @param projectId 项目 ID
     * @return 该项目的生成任务列表
     */
    @GetMapping("/projects/{projectId}/generations")
    public Result<List<GenerationResponse>> listByProject(@PathVariable(value = "projectId") Long projectId) {
        log.info("查询项目生成记录：{}", projectId);
        return Result.success(generationService.listByProject(projectId));
    }

    /**
     * 查询当前登录用户的全部生成记录。
     *
     * @return 当前用户的生成任务列表
     */
    @GetMapping("/generations")
    public Result<List<GenerationResponse>> listAll() {
        log.info("查询我的所有生成记录");
        return Result.success(generationService.listAll());
    }

}
