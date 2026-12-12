package com.housedesign.Service.impl;

import org.springframework.stereotype.Service;

import com.housedesign.Service.PersonalService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.request.UpdateRequest;
import com.housedesign.dto.response.PersonalDataResponse;
import com.housedesign.entity.User;
import com.housedesign.mapper.UserMapper;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;

/**
 * 当前用户个人资料查询与更新实现。
 *
 * <p>用户 ID 始终取自登录上下文，不接受前端传入；响应中的邮箱只返回掩码形式。</p>
 */
@Service
@RequiredArgsConstructor
public class PersonalServiceImpl implements PersonalService {
    /** 用户表 Mapper，用于读取和更新当前登录用户。 */
    private final UserMapper userMapper;

    /**
     * 查询登录上下文中当前用户的个人资料。
     *
     * @return 用户 ID、用户名、昵称、头像和掩码邮箱
     */
    @Override
    public PersonalDataResponse searchById() {
        // 1.当前用户 ID 由 JwtInterceptor 解析 token 后放入，无需传参
        Long userId = UserContext.getUserId();
        User user = userMapper.selectById(userId);
        // 2. 将个人信息写入personalData
        return toResponse(user);
    }

    /**
     * 更新当前用户的非空头像或昵称，并回显最新资料。
     *
     * @param updateRequest 头像 URL 和昵称；两者不能同时为空白
     * @return 更新后的个人资料
     * @throws BusinessException 没有可更新字段时返回 400
     */
    @Override
    public PersonalDataResponse updatePersonalData(UpdateRequest updateRequest) {
        // 1.当前用户 ID 由 JwtInterceptor 解析 token 后放入，无需传参
        Long userId = UserContext.getUserId();
        User user = userMapper.selectById(userId);
        // 2.修改用户信息
        if ((updateRequest.getAvatar() == null
                || updateRequest.getAvatar().isBlank())
                && (updateRequest.getNickname() == null
                        || updateRequest.getNickname().isBlank())) {
            throw new BusinessException(400, "更改不能为空");
        }
        if (!(updateRequest.getAvatar() == null || updateRequest.getAvatar().isBlank())) {
            user.setAvatar(updateRequest.getAvatar());
        }
        if (!(updateRequest.getNickname() == null || updateRequest.getNickname().isBlank())) {
            user.setNickname(updateRequest.getNickname());
        }

        // 3.更新数据库信息
        userMapper.updateById(user);
        // 4.PersonalData回显
        return toResponse(user);
    }

    /**
     * 将用户实体转换为个人资料响应 DTO，并生成邮箱掩码。
     *
     * @param user 用户实体
     * @return 不包含密码和完整邮箱的个人资料响应
     */
    private PersonalDataResponse toResponse(User user) {
        PersonalDataResponse personalData = new PersonalDataResponse();
        personalData.setId(user.getId());
        personalData.setUsername(user.getUsername());
        personalData.setNickname(user.getNickname());
        personalData.setAvatar(user.getAvatar());
        personalData.setMaskedEmail(maskEmail(user.getEmail()));
        return personalData;
    }

    /**
     * 生成邮箱掩码，例如 zhangsan@qq.com 转为 z***@qq.com。
     *
     * @param email 完整邮箱地址
     * @return 掩码邮箱；邮箱为空或缺少有效 @ 前缀时返回 null
     */
    private String maskEmail(String email) {
        if (StrUtil.isBlank(email) || email.indexOf('@') <= 0) {
            return null;
        }
        return email.charAt(0) + "***" + email.substring(email.indexOf('@'));
    }

}
