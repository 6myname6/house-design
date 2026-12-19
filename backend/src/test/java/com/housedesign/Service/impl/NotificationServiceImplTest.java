package com.housedesign.Service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.NotificationService;
import com.housedesign.Utils.UserContext;
import com.housedesign.dto.response.InteractionNotificationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.entity.DesignProject;
import com.housedesign.entity.Notification;
import com.housedesign.entity.Post;
import com.housedesign.entity.User;
import com.housedesign.mapper.NotificationMapper;
import com.housedesign.mapper.PostMapper;
import com.housedesign.mapper.ProjectMapper;
import com.housedesign.mapper.UserMapper;

/**
 * 站内通知服务单元测试（R-6）。
 *
 * <p>覆盖：生成成功/失败通知内容与字段、自赞不通知、互动消息列表批量置已读并补全触发者资料。</p>
 */
class NotificationServiceImplTest {

    /** 当前登录用户测试 ID。 */
    private static final long ME = 100L;
    /** 互动触发者测试 ID。 */
    private static final long ACTOR = 200L;

    /** 通知表 Mapper 模拟对象。 */
    private NotificationMapper notificationMapper;
    /** 项目表 Mapper 模拟对象。 */
    private ProjectMapper projectMapper;
    /** 帖子表 Mapper 模拟对象。 */
    private PostMapper postMapper;
    /** 用户表 Mapper 模拟对象。 */
    private UserMapper userMapper;
    /** 被测通知服务。 */
    private NotificationServiceImpl notificationService;

    /**
     * 初始化模拟依赖并绑定当前登录用户上下文。
     */
    @BeforeEach
    void setUp() {
        notificationMapper = mock(NotificationMapper.class);
        projectMapper = mock(ProjectMapper.class);
        postMapper = mock(PostMapper.class);
        userMapper = mock(UserMapper.class);
        notificationService = new NotificationServiceImpl(
                notificationMapper, projectMapper, postMapper, userMapper);
        UserContext.setUserId(ME);
    }

    /**
     * 清理线程上下文，避免影响其他用例。
     */
    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void generationSuccessWritesSystemNotification() {
        DesignProject project = new DesignProject();
        project.setId(5L);
        project.setName("原木风两居");
        when(projectMapper.selectById(5L)).thenReturn(project);

        notificationService.notifyGenerationResult(ME, 5L, 12L, true, null);

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper).insert(captor.capture());
        Notification saved = captor.getValue();
        assertEquals(ME, saved.getUserId());
        assertEquals(NotificationService.CATEGORY_SYSTEM, saved.getCategory());
        assertEquals(NotificationService.TYPE_GENERATION_SUCCESS, saved.getType());
        assertEquals("效果图生成完成", saved.getTitle());
        assertEquals("你的项目《原木风两居》装修效果图已生成完成", saved.getContent());
        assertEquals(5L, saved.getProjectId());
        assertEquals(12L, saved.getTaskId());
        assertEquals(0, saved.getIsRead());
    }

    @Test
    void generationFailureIncludesReason() {
        DesignProject project = new DesignProject();
        project.setId(4L);
        project.setName("北欧三居");
        when(projectMapper.selectById(4L)).thenReturn(project);

        notificationService.notifyGenerationResult(ME, 4L, 11L, false, "模型额度不足");

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationMapper).insert(captor.capture());
        Notification saved = captor.getValue();
        assertEquals(NotificationService.TYPE_GENERATION_FAILED, saved.getType());
        assertEquals("效果图生成失败", saved.getTitle());
        assertEquals("你的项目《北欧三居》生成失败：模型额度不足", saved.getContent());
    }

    @Test
    void selfLikeDoesNotCreateNotification() {
        Post post = new Post();
        post.setId(7L);
        post.setUserId(ACTOR);
        when(postMapper.selectById(7L)).thenReturn(post);

        notificationService.notifyPostLiked(7L, ACTOR);

        verify(notificationMapper, never()).insert(any(Notification.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void listInteractionsMarksReadAndFillsActor() {
        Notification row = new Notification();
        row.setId(31L);
        row.setUserId(ME);
        row.setCategory(NotificationService.CATEGORY_INTERACTION);
        row.setType(NotificationService.TYPE_POST_LIKED);
        row.setActorId(ACTOR);
        row.setPostId(7L);
        row.setTitle("收到新点赞");
        row.setContent("小筑 赞了你的帖子：原木风客厅分享");
        Page<Notification> page = new Page<>(1, 20);
        page.setRecords(List.of(row));
        page.setTotal(1L);
        when(notificationMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);
        User actor = new User();
        actor.setId(ACTOR);
        actor.setNickname("小筑");
        actor.setAvatar("https://example.com/a.png");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(actor));

        PageResult<InteractionNotificationResponse> result = notificationService.listInteractions(1, 20);

        verify(notificationMapper).markCategoryRead(eq(ME), eq(NotificationService.CATEGORY_INTERACTION));
        assertEquals(1L, result.getTotal());
        InteractionNotificationResponse record = result.getRecords().get(0);
        assertEquals(ACTOR, record.getActorId());
        assertEquals("小筑", record.getActorNickname());
        assertEquals("https://example.com/a.png", record.getActorAvatar());
        assertEquals(7L, record.getPostId());
        assertNull(record.getCommentId());
    }
}
