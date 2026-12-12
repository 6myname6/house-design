package com.housedesign.Service;

import java.util.List;

import com.housedesign.dto.response.GenerationResponse;

/**
 * 户型效果图与照片漫游生成服务。
 *
 * <p>生成任务异步执行，发起时通过 Redis 占位保证同一项目同时只有一个任务；
 * 查询接口仅允许任务所属用户访问。</p>
 */
public interface GenerationService {

    /**
     * 基于本人项目的户型图发起异步生成任务。
     *
     * <p>校验项目归属和设计图后抢占项目级 Redis 占位，写入 PENDING 记录并提交线程池；
     * 线程池拒绝时将任务置为 FAILED 并释放占位。</p>
     *
     * @param projectId 设计项目 ID
     * @return 已创建的 PENDING 生成任务
     */
    GenerationResponse generateRequest(Long projectId);

    /**
     * 查询单个生成任务的状态和结果。
     *
     * @param id 生成任务 ID
     * @return 任务状态、效果图、全景图及场景配置等信息
     */
    GenerationResponse querySingleTask(Long id);

    /**
     * 查询某项目下的生成记录，按创建时间倒序排列，仅限项目所属用户。
     *
     * @param projectId 设计项目 ID
     * @return 该项目的生成记录列表
     */
    List<GenerationResponse> listByProject(Long projectId);

    /**
     * 查询当前用户的所有生成记录，按创建时间倒序排列。
     *
     * @return 当前用户的生成记录列表
     */
    List<GenerationResponse> listAll();

}
