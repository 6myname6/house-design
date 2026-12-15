package com.housedesign.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 外置提示词加载：文件可读、关键契约存在、缺失文件快速失败 */
class PromptLoaderTest {

    private final PromptLoader promptLoader = new PromptLoader();

    @Test
    void loadsChatSystemPromptWithSafetySection() {
        String prompt = promptLoader.load("chat-system.md");
        assertFalse(prompt.isBlank());
        assertTrue(prompt.contains("# 角色设定"));
        assertTrue(prompt.contains("# 输入要求"));
        assertTrue(prompt.contains("# 输出要求"));
        assertTrue(prompt.contains("# 安全约束"));
        // 二次调用命中内存缓存，内容保持一致
        assertEquals(prompt, promptLoader.load("chat-system.md"));
    }

    @Test
    void floorPlanPromptKeepsJsonContractWithoutRoomLimit() {
        String prompt = promptLoader.load("floorplan-system.md");
        assertTrue(prompt.contains("\"apartmentType\""));
        assertTrue(prompt.contains("\"rooms\""));
        // 房间数不设上限：提示词中不得残留数量占位符，避免被误替换成固定上限
        assertFalse(prompt.contains("{{maxRooms}}"));
    }

    @Test
    void floorPlanUserPromptIsExternalized() {
        String prompt = promptLoader.load("floorplan-user.md");
        assertFalse(prompt.isBlank());
        assertTrue(prompt.contains("isFloorPlan"));
        // 二次调用命中内存缓存，内容保持一致
        assertEquals(prompt, promptLoader.load("floorplan-user.md"));
    }

    @Test
    void missingPromptFileFailsFast() {
        assertThrows(IllegalStateException.class, () -> promptLoader.load("not-exists.md"));
    }
}
