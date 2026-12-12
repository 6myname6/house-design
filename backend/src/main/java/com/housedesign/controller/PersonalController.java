package com.housedesign.controller;

import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.housedesign.Service.PersonalService;
import com.housedesign.Utils.Result;
import com.housedesign.common.EmailBindService;
import com.housedesign.common.PasswordChangeService;
import com.housedesign.dto.request.EmailBindCodeRequest;
import com.housedesign.dto.request.EmailBindRequest;
import com.housedesign.dto.request.PasswordChangeRequest;
import com.housedesign.dto.request.PasswordCodeRequest;
import com.housedesign.dto.request.UpdateRequest;
import com.housedesign.dto.response.PersonalDataResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * 个人中心接口：查询和修改个人资料，并提供登录状态下的密码修改、邮箱绑定与换绑能力。
 */
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@RestController
public class PersonalController {

    /** 个人资料查询与更新服务。 */
    private final PersonalService personalService;

    /** 登录状态下的密码验证码发送与密码修改服务。 */
    private final PasswordChangeService passwordChangeService;

    /** 邮箱绑定、换绑验证码发送及确认服务。 */
    private final EmailBindService emailBindService;
    // private PersonalData personalData; 并发隐患

    /**
     * 查询当前登录用户的完整个人信息用于页面回显。
     *
     * @return 当前用户的个人资料
     */
    @GetMapping("/me")
    public Result<PersonalDataResponse> searchAll() {
        // 调用Service查询
        // 查询回显个人信息
        return Result.success(personalService.searchById());
    }

    /**
     * 更新当前登录用户的个人资料，并返回更新后的信息。
     *
     * @param updateRequest 待更新的个人资料字段
     * @return 更新后的个人资料
     */
    @PutMapping("/me")
    public Result<PersonalDataResponse> updatePersonalData(@RequestBody @Valid UpdateRequest updateRequest) {
        // 调用Service更新字段并返回
        return Result.success(personalService.updatePersonalData(updateRequest));
    }

    /**
     * 发送修改密码验证码；需登录，收件地址由后端根据当前用户绑定信息决定。
     *
     * @param request 验证码接收渠道等参数
     * @return 无业务数据的成功响应
     */
    @PostMapping("/password/code")
    public Result<String> sendPasswordCode(@RequestBody @Valid PasswordCodeRequest request) {
        passwordChangeService.sendChangeCode(request.getChannel());
        return Result.success();
    }

    /**
     * 校验验证码并修改当前用户密码；成功后当前令牌会被拉黑，需要重新登录。
     *
     * @param request 验证码渠道、验证码及新密码等参数
     * @param authHeader 包含 Bearer 前缀的 Authorization 请求头
     * @return 提示密码修改成功并要求重新登录的信息
     */
    @PostMapping("/password/change")
    public Result<String> changePassword(@RequestBody @Valid PasswordChangeRequest request,
            @RequestHeader("Authorization") String authHeader) {
        String token = authHeader.substring(7);
        passwordChangeService.changePassword(request.getChannel(), request.getCode(), request.getNewPassword(),
                token);
        return Result.success("密码修改成功，请重新登录");
    }

    /**
     * 向待绑定或换绑的新邮箱发送验证码；需登录，且新邮箱必须尚未被其他账号占用。
     *
     * @param request 待绑定的新邮箱地址
     * @return 无业务数据的成功响应
     */
    @PostMapping("/bind/email/code")
    public Result<String> sendEmailBindCode(@RequestBody @Valid EmailBindCodeRequest request) {
        emailBindService.sendBindCode(request.getEmail());
        return Result.success();
    }

    /**
     * 校验邮箱验证码并确认绑定或换绑；成功后个人信息中的邮箱掩码随之刷新，不影响登录态。
     *
     * @param request 新邮箱地址及收到的验证码
     * @return 邮箱绑定或换绑结果提示
     */
    @PostMapping("/bind/email")
    public Result<String> bindEmail(@RequestBody @Valid EmailBindRequest request) {
        return Result.success(emailBindService.bindEmail(request.getEmail(), request.getCode()));
    }

}
