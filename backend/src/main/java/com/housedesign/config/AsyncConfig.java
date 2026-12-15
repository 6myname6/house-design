package com.housedesign.config;

import java.util.concurrent.ThreadPoolExecutor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 异步任务配置类
 * 
 * 定义了3个异步任务线程池：generationExecutor（生成任务编排）、
 * roomImageExecutor（单房间生图子任务）和kbExecutor（知识库入库任务）
 */
@Configuration
public class AsyncConfig {
    /**
     * 生成任务编排线程池。
     *
     * <p>
     * 与知识库入库线程池隔离：生成任务包含户型识别、文生图等外部 HTTP 调用，
     * 以及 MySQL、Redis 和 COS 操作，与入库任务抢线程会导致两边都变慢。
     * </p>
     *
     * <p>
     * 容量约定：队列容量必须显著小于 maxPoolSize 能覆盖的任务量，否则线程池会先塞满队列、
     * 永远不触发扩容（queueCapacity=100 时 maxPoolSize=2 形同虚设），大量任务静默排队数十分钟。
     * 现在 2+20 后即扩容到 4，再多则快速拒绝走 503。
     * </p>
     *
     * @return 生成线程池，Bean 名 generationExecutor（按字段名注入）
     */
    @Bean(name = "generationExecutor")
    public ThreadPoolTaskExecutor generationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);// 常态并发生成项目数
        executor.setMaxPoolSize(4);// 积压时最多扩到4个并发项目
        executor.setQueueCapacity(20);// 等待队列：超过 2+20 即扩容，再满直接拒绝
        executor.setThreadNamePrefix("gen-");// 线程名前缀
        // 队列满时由调用线程抛 TaskRejectedException（默认即 AbortPolicy，这里显式声明：
        // 业务层据此把 PENDING 任务置 FAILED 并返回 503，避免任务永久卡 PENDING）
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 优雅停机：应用关闭时最多等待 60s 让在跑的生成任务走完状态机，不暴力杀线程
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    /**
     * 单房间生图子任务线程池。
     *
     * <p>
     * 独立于 generationExecutor：生成编排线程会阻塞等待房间结果，若房间子任务提交到同一个池，
     * 池内线程互相等待会耗尽线程（父子任务同池饥饿）。拆开后 room 池容量即"全系统同时进行的
     * 生图请求数"上限，也是给上游百炼的天然限流阀。
     * </p>
     *
     * @return 房间生图线程池，Bean 名 roomImageExecutor（按字段名注入）
     */
    @Bean(name = "roomImageExecutor")
    public ThreadPoolTaskExecutor roomImageExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);// 单项目最多4间并发出图
        executor.setMaxPoolSize(6);// 多项目叠加时最多6个并发生图请求
        executor.setQueueCapacity(50);// 房间任务排队上限（房间数已取消上限，留足余量）
        executor.setThreadNamePrefix("room-");// 线程名前缀，日志里可区分
        // 房间任务被拒绝会让整套生成白跑（已出的图全部丢弃），代价高于排队，
        // 因此降级为调用线程（gen-）自行执行，退化成串行但不失败
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.CallerRunsPolicy());
        // 优雅停机：与应用整体停机窗口对齐，避免生图请求被硬杀导致上游任务占额度
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(60);
        executor.initialize();
        return executor;
    }

    /**
     * 知识库入库专用线程池。
     *
     * <p>
     * 与出图线程池隔离：入库包含 HTTP 调用（Embedding）和双库写入，
     * 与生成任务抢线程会导致两边都变慢。
     * </p>
     *
     * @return 入库线程池，Bean 名 kbExecutor（按字段名注入）
     */
    @Bean(name = "kbExecutor")
    public ThreadPoolTaskExecutor kbExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);// 同时只跑1个入库任务
        executor.setMaxPoolSize(2);// 积压时最多扩容到2
        executor.setQueueCapacity(100);// 排队上限
        executor.setThreadNamePrefix("kb-");// 线程名前缀，日志里可区分
        // 队列满了抛TaskRejectedException，业务层兜底置 FAILED，避免任务静默丢失
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        // 优雅停机：应用关闭时最多等待 30s，让在跑的入库任务收尾
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

}
