package com.housedesign.Service;

import com.housedesign.dto.message.FeedFanoutMessage;

/**
 * 发帖扇出服务（C-13）。
 *
 * <p>负责 outbox 中继投递与扇出消息消费处理：普通作者（PUSH）发帖后分页拉取粉丝列表，
 * 批量写入粉丝收件箱 ZSet，并把处理进度回写 outbox 以支持断点续跑。</p>
 */
public interface FeedFanoutService {

    /**
     * 扫描 t_feed_outbox 中待投递与 SENT 超时的任务，向 RocketMQ 发送扇出消息。
     *
     * <p>投递失败按退避更新重试次数与下次重试时间，超过上限置 FAILED 并记录告警日志。</p>
     */
    void relayPendingOutbox();

    /**
     * 处理一条扇出消息：分页拉取作者粉丝并批量写入收件箱，全部完成后将任务置 DONE。
     *
     * <p>消费幂等：ZADD 同 member/score 天然去重，任务重试时从 cursor_follower_id 续跑。</p>
     *
     * @param message 扇出消息
     */
    void handleFanoutMessage(FeedFanoutMessage message);
}
