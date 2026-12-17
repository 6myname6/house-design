package com.housedesign.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 发帖扇出任务实体，对应表 t_feed_outbox（C-13）。
 *
 * <p>与帖子写入同事务登记，仅 PUSH（写扩散）帖子入表；记录投递状态与粉丝分页游标，
 * 保证扇出任务不丢、消费中断后可断点续跑。</p>
 */
@Data
@TableName("t_feed_outbox")
public class FeedOutbox {

    /** 主键（PK，自增） */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 帖子 ID（逻辑外键 → t_post.id，唯一） */
    private Long postId;

    /** 作者用户 ID（逻辑外键 → t_user.id） */
    private Long authorId;

    /** 分发模式快照：0=PUSH 写扩散 / 1=PULL 读扩散 */
    private Integer deliveryMode;

    /** 任务状态：0=PENDING / 1=SENT / 2=DONE / 3=FAILED */
    private Integer status;

    /** 已处理到的粉丝分页游标（本批最大 follower_id） */
    private Long cursorFollowerId;

    /** 已重试次数 */
    private Integer retryCount;

    /** 下次允许重试时间 */
    @TableField("next_retry_at")
    private LocalDateTime nextRetryAt;

    /** 最近一次失败原因（截断，不含敏感信息） */
    @TableField("last_error")
    private String lastError;

    /** 创建时间 */
    @TableField("created_at")
    private LocalDateTime createdAt;

    /** 更新时间（SENT 超时重发依据） */
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
