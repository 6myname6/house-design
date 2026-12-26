package com.housedesign.job;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import com.housedesign.common.PostBloomFilter;
import com.housedesign.mapper.PostMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 布隆过滤器启动重建任务（C-14）。
 *
 * <p>应用启动后按主键游标分批（每批 1000）扫描 {@code t_post} 收集现存帖子 ID，
 * 全部收集完成后一次性调用 {@link PostBloomFilter#rebuild(List)} 重建位图。
 * 必须等全部 ID 收集完再 rebuild：rebuild 成功即置为就绪并开启拦截，
 * 若分批就绪会导致尚未扫描到的存量帖子被误判不存在（假阴性）。</p>
 *
 * <p>任一环节失败仅记 warn，不阻塞启动；位图保持未就绪状态，读链路布隆 fail-open 不拦截，
 * 下次启动重试重建。</p>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PostBloomInitJob implements ApplicationRunner {

    /** 帖子表 Mapper：分批游标扫描存量帖子 ID。 */
    private final PostMapper postMapper;

    /** 布隆过滤器：收集完成后全量重建位图。 */
    private final PostBloomFilter postBloomFilter;

    /** 单批查询条数：控制单次 SELECT 内存与耗时。 */
    private static final int BATCH_SIZE = 1000;

    /**
     * 启动后重建布隆位图；异常仅告警，不阻塞应用启动。
     *
     * @param args 应用启动参数（未使用）
     */
    @Override
    public void run(ApplicationArguments args) {
        try {
            List<Long> postIds = new ArrayList<>();
            Long lastId = 0L;
            // 主键游标分批查询：比 OFFSET 分页稳定，插入新帖不会导致漏读或重复
            while (true) {
                List<Long> batch = postMapper.selectIdsAfter(lastId, BATCH_SIZE);
                if (batch == null || batch.isEmpty()) {
                    break;
                }
                postIds.addAll(batch);
                lastId = batch.get(batch.size() - 1);
                if (batch.size() < BATCH_SIZE) {
                    break;
                }
            }
            // 收集完成一次性重建：rebuild 成功才置就绪并开启拦截，避免分批就绪造成假阴性
            postBloomFilter.rebuild(postIds);
        } catch (RuntimeException e) {
            // 重建失败不阻塞启动：位图未就绪时读链路 fail-open，不拦截任何请求
            log.warn("布隆过滤器启动重建失败，本次启动不启用布隆拦截（fail-open）：error={}", e.getMessage());
        }
    }
}
