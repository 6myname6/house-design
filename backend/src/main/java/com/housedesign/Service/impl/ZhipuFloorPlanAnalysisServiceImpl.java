package com.housedesign.Service.impl;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.housedesign.Service.FloorPlanAnalysisService;
import com.housedesign.common.NonFloorPlanException;
import com.housedesign.common.PromptLoader;
import com.housedesign.dto.ai.FloorPlanResult;
import com.housedesign.dto.ai.RoomBBox;
import com.housedesign.dto.ai.RoomPlan;
import com.housedesign.entity.DesignProject;

import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.response.ChatResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 基于阿里云百炼视觉模型（LangChain4j ChatModel，Qwen3-VL-Plus）的户型图识别。
 *
 * 数据流：户型图 COS 公网 URL（公共读，云端可直接拉取）→
 * 外置系统契约 + 外置任务说明 + 图片 → VLM → 剥离代码围栏 → Jackson 反序列化 →
 * 结构校验与规范化（连接双向闭合 / 房间数上限 / 尺寸朝向家具清洗 / bbox 裁剪 / 入口兜底）。
 *
 * 模型调用、解析或结构校验失败抛 IllegalStateException，由上层异步流水线决定重试与 FAILED 落库；
 * 模型明确判定图片不是户型图时抛 NonFloorPlanException，上层据此跳过重试。
 * 不在本类吞异常或兜底固定户型（避免产出与用户户型无关的漫游）。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ZhipuFloorPlanAnalysisServiceImpl implements FloorPlanAnalysisService {

    /** 户型识别系统提示词文件名：定义角色、JSON 契约与硬性约束，外置于 prompts/ 目录 */
    private static final String SYSTEM_PROMPT_FILE = "floorplan-system.md";

    /** 户型识别任务说明文件名：定义输入、任务、边界与输出格式，与系统提示同由 PromptLoader 缓存 */
    private static final String USER_PROMPT_FILE = "floorplan-user.md";

    /** 单房间允许保留的家具与固定设施数量上限，超出截断，避免生图提示词过长 */
    private static final int MAX_FURNITURE = 8;

    /** 合法的房间主采光朝向取值，模型输出其他值一律按无法判断处理 */
    private static final Set<String> ORIENTATIONS =
            Set.of("南", "北", "东", "西", "东南", "西南", "东北", "西北");

    /** 百炼视觉对话模型客户端（Qwen3-VL-Plus），用于识别图片中的户型结构。 */
    private final ChatModel chatModel;
    /** Jackson 序列化工具，用于将模型输出的 JSON 转换为户型 DTO。 */
    private final ObjectMapper objectMapper;
    /** 外置提示词加载器，负责读取并缓存系统提示词与用户任务说明。 */
    private final PromptLoader promptLoader;

    /** 允许保留的最大房间数，同时用于提示词占位符和结果截断。 */
    @Value("${app.ai.max-rooms:6}")
    private int maxRooms;

    /**
     * 调用视觉模型识别项目户型图，并解析、校验和规范化结构化结果。
     *
     * @param project 设计项目，必须包含可公网访问的 designImageUrl
     * @return 房间、相邻关系、门方位、尺寸/朝向/家具、bbox 和入口房间均已规范化的户型结果
     * @throws NonFloorPlanException 模型判定图片不是户型图时抛出，属于不重试的确定性失败
     * @throws IllegalStateException 户型图缺失、模型调用失败、JSON 无法解析、没有房间或结构校验失败时抛出
     */
    @Override
    public FloorPlanResult analyze(DesignProject project) {
        String imageUrl = project.getDesignImageUrl();
        if (!StringUtils.hasText(imageUrl)) {
            throw new IllegalStateException("项目没有户型图，无法识别");
        }

        // 1.组装多模态消息（外置系统契约 + 外置任务说明 + 户型图，两份提示词均只读一次并缓存）
        SystemMessage systemMessage = SystemMessage.from(buildSystemPrompt());
        List<Content> contents = List.of(
                TextContent.from(promptLoader.load(USER_PROMPT_FILE)),
                buildImageContent(imageUrl));

        // 2.调视觉模型
        String raw;
        try {
            ChatResponse response = chatModel.chat(systemMessage, UserMessage.from(contents));
            raw = response.aiMessage().text();
            log.info("户型识别原始响应：projectId={}, resp={}", project.getId(), abbreviate(raw, 800));
        } catch (Exception e) {
            log.warn("户型识别视觉模型调用失败：projectId={}", project.getId(), e);
            throw new IllegalStateException("户型图识别模型调用失败：" + safeMessage(e), e);
        }

        // 3.解析 + 校验规范化
        FloorPlanResult result = parse(raw);
        normalize(result);
        log.info("户型识别成功：projectId={}, 户型={}, 房间数={}, 入口={}",
                project.getId(), result.getApartmentType(), result.getRooms().size(), result.getEntryRoomId());
        return result;
    }

    // ---- 消息构造 ----

    /**
     * 取外置提示词并回填动态参数：文件由 PromptLoader 读一次后常驻内存，这里只做字符串替换。
     *
     * @return 完整的系统提示词全文
     */
    private String buildSystemPrompt() {
        return promptLoader.load(SYSTEM_PROMPT_FILE)
                .replace("{{maxRooms}}", String.valueOf(maxRooms));
    }

    /**
     * 构造视觉模型所需的图片内容。
     *
     * <p>户型图已统一持久化到对象存储并可公网读取，因此直接传递 URL，由模型侧下载。</p>
     *
     * @param imageUrl 户型图公网 URL
     * @return LangChain4j 图片消息内容
     */
    private ImageContent buildImageContent(String imageUrl) {
        return ImageContent.from(URI.create(imageUrl));
    }

    // ---- 解析与规范化 ----

    /**
     * 剥离代码围栏并将模型原文反序列化为户型结果，同时校验房间列表非空。
     *
     * @param raw 模型返回的原始文本
     * @return 尚未做连接和坐标规范化的户型结果
     * @throws NonFloorPlanException 模型判定图片不是户型图时抛出，属于确定性失败
     * @throws IllegalStateException 没有房间、JSON 解析失败或反序列化异常时抛出
     */
    private FloorPlanResult parse(String raw) {
        String json = stripCodeFence(raw);
        try {
            FloorPlanResult result = objectMapper.readValue(json, FloorPlanResult.class);
            if (result == null) {
                throw new IllegalStateException("识别结果为空");
            }
            if (Boolean.FALSE.equals(result.getIsFloorPlan())) {
                throw new NonFloorPlanException("图片不是户型图，无法识别");
            }
            if (result.getRooms() == null || result.getRooms().isEmpty()) {
                throw new IllegalStateException("识别结果中没有房间");
            }
            return result;
        } catch (NonFloorPlanException | IllegalStateException e) {
            // 确定性结论原样抛出，不被下面的解析失败兜底改写
            throw e;
        } catch (Exception e) {
            log.warn("户型识别 JSON 解析失败：raw={}", abbreviate(raw, 300), e);
            throw new IllegalStateException("户型识别结果无法解析：" + abbreviate(raw, 200), e);
        }
    }

    /**
     * 校验并规范化 VLM 输出：
     * 房间数截断 → id/name 清洗唯一 → 尺寸/朝向/家具清洗 → connects 去噪 → 双向闭合 → doorSides 对齐 → bbox 裁剪 → 入口兜底。
     *
     * @param result 待原地规范化的户型结果
     * @throws IllegalStateException 房间缺少 id/name、规范化后 id 重复等结构问题时抛出
     */
    private void normalize(FloorPlanResult result) {
        List<RoomPlan> rooms = result.getRooms();
        if (rooms.size() > maxRooms) {
            log.warn("户型识别房间数 {} 超过上限 {}，截断前 {} 个", rooms.size(), maxRooms, maxRooms);
            result.setRooms(new ArrayList<>(rooms.subList(0, maxRooms)));
            rooms = result.getRooms();
        }

        // 1.id/name 必填、id 规范化为蛇形且唯一，尺寸/朝向/家具字段清洗
        Set<String> ids = new HashSet<>();
        for (RoomPlan room : rooms) {
            if (!StringUtils.hasText(room.getId()) || !StringUtils.hasText(room.getName())) {
                throw new IllegalStateException("识别结果存在缺少 id/name 的房间");
            }
            room.setId(normalizeId(room.getId()));
            room.setName(room.getName().trim());
            if (!ids.add(room.getId())) {
                throw new IllegalStateException("识别结果房间 id 重复：" + room.getId());
            }
            if (room.getConnects() == null) {
                room.setConnects(new ArrayList<>());
            }
            room.setWidthM(normalizeMeters(room.getWidthM()));
            room.setDepthM(normalizeMeters(room.getDepthM()));
            room.setOrientation(normalizeOrientation(room.getOrientation()));
            room.setFurniture(normalizeFurniture(room.getFurniture()));
        }

        // 2.connects 清洗：去空去重、剔除自连与不存在的 id
        for (RoomPlan room : rooms) {
            LinkedHashSet<String> connects = new LinkedHashSet<>();
            for (String c : room.getConnects()) {
                if (!StringUtils.hasText(c)) {
                    continue;
                }
                String id = normalizeId(c);
                if (ids.contains(id) && !id.equals(room.getId())) {
                    connects.add(id);
                }
            }
            room.setConnects(new ArrayList<>(connects));
        }

        // 3.双向闭合 + doorSides 与 connects 同序对齐 + bbox 裁剪
        for (RoomPlan room : rooms) {
            for (String targetId : room.getConnects()) {
                RoomPlan target = findById(rooms, targetId);
                if (!target.getConnects().contains(room.getId())) {
                    target.getConnects().add(room.getId());
                }
            }
            List<String> sides = room.getDoorSides() == null ? List.of() : room.getDoorSides();
            List<String> aligned = new ArrayList<>();
            for (int i = 0; i < room.getConnects().size(); i++) {
                aligned.add(normalizeDoorSide(i < sides.size() ? sides.get(i) : null));
            }
            room.setDoorSides(aligned);
            room.setBbox(normalizeBBox(room.getBbox()));
        }

        // 4.entryRoomId 必须存在；缺失时优先客厅，再退首个房间
        String entry = StringUtils.hasText(result.getEntryRoomId()) ? normalizeId(result.getEntryRoomId()) : null;
        if (entry == null || !ids.contains(entry)) {
            entry = rooms.stream().map(RoomPlan::getId)
                    .filter(id -> id.contains("living"))
                    .findFirst()
                    .orElse(rooms.get(0).getId());
        }
        result.setEntryRoomId(entry);
    }

    /**
     * 按已规范化的房间 ID 查找房间。
     *
     * @param rooms 房间列表
     * @param id 目标房间 ID
     * @return 匹配的房间
     * @throws java.util.NoSuchElementException 调用方已过滤无效连接，正常情况下不会找不到；不存在时由流抛出
     */
    private RoomPlan findById(List<RoomPlan> rooms, String id) {
        return rooms.stream().filter(r -> r.getId().equals(id)).findFirst().orElseThrow();
    }

    /**
     * 将房间 ID 或连接 ID 转为小写蛇形形式，非字母、数字和下划线字符统一替换为下划线。
     *
     * @param raw 原始 ID
     * @return 规范化后的 ID
     */
    private String normalizeId(String raw) {
        return raw.trim().toLowerCase().replaceAll("[^a-z0-9_]", "_");
    }

    /**
     * 将模型输出的门方位规范化为 left、right 或 center。
     *
     * @param side 原始门方位，可为空或其他无法识别的值
     * @return 规范化门方位；空值和未知值统一为 center
     */
    private String normalizeDoorSide(String side) {
        if (side == null) {
            return "center";
        }
        return switch (side.trim().toLowerCase()) {
            case "left" -> "left";
            case "right" -> "right";
            default -> "center";
        };
    }

    /**
     * 将房间归一化 bbox 的坐标和宽高裁剪到 0 至 1 的图片范围内，并剔除过小区域。
     *
     * @param b 原始 bbox，允许为空或缺少必要坐标
     * @return 原地修正后的 bbox；信息不完整或宽高不超过 0.01 时返回 null
     */
    private RoomBBox normalizeBBox(RoomBBox b) {
        if (b == null || b.getX() == null || b.getY() == null || b.getW() == null || b.getH() == null) {
            return null;
        }
        double x = clamp(b.getX(), 0d, 1d);
        double y = clamp(b.getY(), 0d, 1d);
        double w = clamp(b.getW(), 0d, 1d - x);
        double h = clamp(b.getH(), 0d, 1d - y);
        if (w <= 0.01d || h <= 0.01d) {
            return null;
        }
        b.setX(x);
        b.setY(y);
        b.setW(w);
        b.setH(h);
        return b;
    }

    /**
     * 将数值限制在指定闭区间内。
     *
     * @param v 原始数值
     * @param min 允许的最小值
     * @param max 允许的最大值
     * @return 裁剪后的数值
     */
    private double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    // ---- 尺寸 / 朝向 / 家具清洗 ----

    /**
     * 校验开间/进深米数：空值、非正数、NaN 或超过 100 米（明显超出住宅尺度）一律视为无法判断。
     *
     * @param v 模型输出的米数
     * @return 合法米数，或 null 表示无法判断
     */
    private Double normalizeMeters(Double v) {
        if (v == null || v.isNaN() || v <= 0d || v > 100d) {
            return null;
        }
        return v;
    }

    /**
     * 将主采光朝向收敛到固定八方位；容忍模型多加的「朝」前缀，其余取值一律视为无法判断。
     *
     * @param raw 模型输出的朝向
     * @return 合法朝向，或 null 表示无法判断
     */
    private String normalizeOrientation(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String value = raw.trim().replaceFirst("^朝", "");
        return ORIENTATIONS.contains(value) ? value : null;
    }

    /**
     * 清洗家具清单：去空、去重、按原顺序截断到上限；模型漏给时返回空列表便于上层统一判空。
     *
     * @param furniture 模型输出的家具清单，可为 null
     * @return 清洗后的家具清单
     */
    private List<String> normalizeFurniture(List<String> furniture) {
        if (furniture == null) {
            return List.of();
        }
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (String item : furniture) {
            if (StringUtils.hasText(item)) {
                names.add(item.trim());
            }
            if (names.size() >= MAX_FURNITURE) {
                break;
            }
        }
        return new ArrayList<>(names);
    }

    // ---- 小工具 ----

    /**
     * 剥离 VLM 可能包裹的 ```json ... ``` 代码围栏。
     *
     * @param raw 模型原始输出，可为 null
     * @return 去除首尾空白和代码围栏后的 JSON 文本；null 转为空字符串
     */
    private String stripCodeFence(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("```")) {
            s = s.replaceFirst("^```(json|JSON)?", "").trim();
            if (s.endsWith("```")) {
                s = s.substring(0, s.length() - 3).trim();
            }
        }
        return s;
    }

    /**
     * 提取适合写入异常信息的简短错误描述，避免异常消息为空或过长。
     *
     * @param e 模型调用异常
     * @return 截断后的异常消息；消息为空时返回异常类简单名
     */
    private String safeMessage(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : abbreviate(e.getMessage(), 200);
    }

    /**
     * 按最大字符数截断字符串，用于日志和异常详情。
     *
     * @param s 原始字符串，可为 null
     * @param max 最大保留字符数
     * @return null 转为空字符串，未超长时原样返回，否则返回前 max 个字符
     */
    private String abbreviate(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() > max ? s.substring(0, max) : s;
    }
}
