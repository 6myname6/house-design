package com.housedesign.common;

/**
 * 图片不是户型图时抛出的确定性失败。
 *
 * <p>同一张图重试不会改变识别结论，因此上层识别重试逻辑遇到本异常时立即放弃重试，
 * 直接以可读原因把生成任务置为 FAILED，避免白跑一次视觉模型调用。</p>
 */
public class NonFloorPlanException extends RuntimeException {

    /**
     * 创建"非户型图"确定性失败异常。
     *
     * @param message 失败原因，写入任务 error_message 供用户查看
     */
    public NonFloorPlanException(String message) {
        super(message);
    }
}
