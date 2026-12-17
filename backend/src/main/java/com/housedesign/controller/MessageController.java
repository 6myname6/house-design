package com.housedesign.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.MessageService;
import com.housedesign.Utils.Result;
import com.housedesign.dto.request.SendMessageRequest;
import com.housedesign.dto.response.ConversationDetailResponse;
import com.housedesign.dto.response.ConversationResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.dto.response.PrivateMessageResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 好友私信接口：会话列表、与指定用户的会话详情、发送私信。
 */
@RequestMapping("/api/conversations")
@RequiredArgsConstructor
@RestController
@Slf4j
public class MessageController {

    /** 好友私信服务。 */
    private final MessageService messageService;

    /**
     * 分页查询当前用户的私信会话列表，按最后消息时间倒序。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 20，大于 50 时修正为 50
     * @return 会话分页列表
     */
    @GetMapping
    public Result<PageResult<ConversationResponse>> listConversations(
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "20") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 20;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(messageService.listConversations(pageNum, pageSize));
    }

    /**
     * 打开与指定用户的会话：返回对方信息、好友状态与最新一页消息，并清零当前用户未读数。
     *
     * @param peerId 对方用户 ID
     * @param pageNum 页码，1 表示最新一页，小于 1 时修正为 1
     * @param pageSize 每页条数，小于 1 时修正为 30，大于 50 时修正为 50
     * @return 会话详情
     */
    @GetMapping("/{peerId}")
    public Result<ConversationDetailResponse> getConversation(@PathVariable Long peerId,
            @RequestParam(value = "pageNum", defaultValue = "1") int pageNum,
            @RequestParam(value = "pageSize", defaultValue = "30") int pageSize) {
        if (pageNum < 1) {
            pageNum = 1;
        }
        if (pageSize < 1) {
            pageSize = 30;
        }
        if (pageSize > 50) {
            pageSize = 50;
        }
        return Result.success(messageService.getConversation(peerId, pageNum, pageSize));
    }

    /**
     * 向好友发送一条纯文本私信；首次发送时自动创建会话。
     *
     * @param peerId 接收者用户 ID
     * @param request 消息内容，去除首尾空白后 1–500 字
     * @return 新消息
     */
    @PostMapping("/{peerId}/messages")
    public Result<PrivateMessageResponse> sendMessage(@PathVariable Long peerId,
            @RequestBody @Valid SendMessageRequest request) {
        return Result.success(messageService.sendMessage(peerId, request));
    }
}
