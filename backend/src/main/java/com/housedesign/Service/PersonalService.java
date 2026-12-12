package com.housedesign.Service;

import com.housedesign.dto.request.UpdateRequest;
import com.housedesign.dto.response.PersonalDataResponse;

/**
 * 当前用户个人资料查询与维护服务。
 */
public interface PersonalService {

    /**
     * 根据登录上下文查询当前用户的个人资料。
     *
     * @return 用户基础信息及掩码后的邮箱地址
     */
    PersonalDataResponse searchById();

    /**
     * 局部更新当前用户的头像或昵称，并返回更新后的资料。
     *
     * <p>头像和昵称均为空白时拒绝更新；非空白字段才会覆盖原值。</p>
     *
     * @param updateRequest 待更新的头像 URL 和昵称
     * @return 更新后的用户资料及邮箱掩码
     */
    PersonalDataResponse updatePersonalData(UpdateRequest updateRequest);

}
