package com.housedesign.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonFormat;

import lombok.Getter;

/**
 * 设计风格枚举：单一数据源，承担三重职责。
 *
 * 1. 入参校验：前端传 code，后端 fromCode 反查，未命中时返回 null，由调用方决定后续处理
 * 2. 响应展示：label 字段用于 ProjectResponse.styleLabel 给前端展示
 * 3. AI 生成提示：prompt 字段拼入文生图请求，作为风格化提示词
 *
 * 序列化控制：@JsonFormat(shape=OBJECT) 让枚举序列化为 {code, label} 对象，
 * 并通过 {@code @JsonIgnore} 屏蔽 prompt，避免提示词泄露到前端。
 */
@Getter
@JsonFormat(shape = JsonFormat.Shape.OBJECT)
public enum DesignStyle {

    /** 现代简约：以中性灰白、简洁线条和哑光材质为主的风格 */
    MODERN_MINIMALIST(
            "modern-minimalist",
            "现代简约",
            "中性灰白、干净直线、哑光材质、隐形把手、无主灯设计"),

    /** 奶油轻法式：以暖象牙色、柔布艺、拱形元素和复古金点缀为主的风格 */
    CREAM_FRENCH(
            "cream-french",
            "奶油轻法式",
            "暖象牙米色、柔布艺、拱形门洞、复古金点缀、石膏线"),

    /** 意式轻奢：以高级灰、深木、大理石、金属和皮革质感为主的风格 */
    ITALIAN_LUXURY(
            "italian-luxury",
            "意式轻奢",
            "高级灰、深木饰面、大理石、香槟金金属、皮革质感"),

    /** 新中式：以胡桃木、墨灰、青瓷、黄铜和留白对称布局为主的风格 */
    NEW_CHINESE(
            "new-chinese",
            "新中式",
            "胡桃木、墨灰、青瓷、黄铜、留白意境、对称布局"),

    /** 原木风：以橡木、米麻织物、绿植和自然肌理为主的温馨风格 */
    LOG_WOOD(
            "log-wood",
            "原木风",
            "橡木、米麻织物、绿植点缀、温馨明亮、自然肌理");

    /** 前端传入的 code */
    private final String code;

    /** 响应返回的中文标签 */
    private final String label;

    /** 喂给 AI 的风格化提示词（@JsonIgnore 不参与序列化） */
    @JsonIgnore
    private final String prompt;

    /**
     * 创建设计风格枚举实例。
     *
     * @param code   前端传入的风格唯一编码
     * @param label  响应展示的中文风格名称
     * @param prompt 用于 AI 生成的风格提示词
     */
    DesignStyle(String code, String label, String prompt) {
        this.code = code;
        this.label = label;
        this.prompt = prompt;
    }

    /**
     * 按 code 反查枚举。
     *
     * @param code 前端传入的风格编码，可为 null 或空白字符串
     * @return 命中返回对应枚举；null、空白串或未命中返回 null，由调用方决定如何处理
     */
    public static DesignStyle fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (DesignStyle s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        return null;
    }
}
