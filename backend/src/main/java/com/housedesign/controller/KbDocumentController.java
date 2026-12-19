package com.housedesign.controller;

import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.housedesign.Service.KbDocumentService;
import com.housedesign.Utils.Result;
import com.housedesign.common.BusinessException;
import com.housedesign.dto.response.KbDocumentContentResponse;
import com.housedesign.dto.response.KbDocumentCreateResponse;
import com.housedesign.dto.response.KbDocumentResponse;
import com.housedesign.dto.response.PageResult;

import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * 知识库文档管理接口：支持文件或文本录入、详情与分页查询、索引重建及文档删除。
 */
@Slf4j
@RequiredArgsConstructor
@RestController
@Validated
@RequestMapping("/api/kb/documents")
public class KbDocumentController {

    /** 知识库文档服务，负责文档解析、索引、查询和生命周期管理。 */
    private final KbDocumentService kbDocumentService;

    /**
     * 通过上传文件或直接填写文本创建知识库文档，两种录入方式必须且只能选择一种。
     *
     * @param file 上传的文档文件，与 text 二选一
     * @param text 直接录入的文本内容，最长 10 万字符，与 file 二选一
     * @param title 文档标题，最长 255 字符，可为空
     * @param visibility 文档可见范围，默认 PUBLIC
     * @return 新建文档的响应信息，包含后续处理所需标识
     */
    @PostMapping(consumes = "multipart/form-data")
    public Result<KbDocumentCreateResponse> createKbDocument(@RequestParam(required = false, name = "file") MultipartFile file,
            @RequestParam(required = false, name = "text") @Size(max = 100000, message = "文本内容最长 10 万字符") String text,
            @RequestParam(required = false, name = "title") @Size(max = 255, message = "标题最长 255 字符") String title,
            @RequestParam(required = false, defaultValue = "PUBLIC", name = "visibility") String visibility) {
        boolean hasFile = (file != null && !file.isEmpty());
        boolean hasText = (text != null && !text.isBlank());
        if (hasText == false && hasFile == false) {
            throw new BusinessException(400, "请上传文件或填写文本内容");
        }
        if (hasText && hasFile) {
            log.warn("文件和文本只能填一个");
            throw new BusinessException(400, "文件与文本只能选择一种录入方式");
        }
        log.info("开始创建知识库文档");
        return Result.success(kbDocumentService.createKbDocument(file, text, title, visibility));
    }

    /**
     * 查询指定知识库文档的详情与处理状态。
     *
     * @param id 文档 ID
     * @return 文档详情
     */
    @GetMapping("/{id}")
    public Result<KbDocumentResponse> getkbDetail(@PathVariable("id") Long id) {
        log.info("查看id={}的知识库详情", id);
        return Result.success(kbDocumentService.getKbDetail(id));
    }

    /**
     * 查询指定知识库文档的完整正文内容。
     *
     * @param id 文档 ID
     * @return 文档元数据与正文内容
     */
    @GetMapping("/{id}/content")
    public Result<KbDocumentContentResponse> getKbContent(@PathVariable("id") Long id) {
        log.info("查看知识库文档内容 id={}", id);
        return Result.success(kbDocumentService.getKbDocumentContent(id));
    }

    /**
     * 重建指定文档索引：版本号加一后重新解析、切块和向量化，也可用于重试失败文档。
     *
     * @param id 文档 ID
     * @return 重建后的文档状态与详情
     */
    @PostMapping("/{id}/reindex")
    public Result<KbDocumentResponse> reindexKbDocument(@PathVariable("id") Long id) {
        log.info("重建知识库文档索引 id={}", id);
        return Result.success(kbDocumentService.reindexKbDocument(id));
    }

    /**
     * 删除指定文档，并同步清理其分块与向量数据；仅上传者本人可操作。
     *
     * @param id 待删除文档 ID
     * @return 无业务数据的成功响应
     */
    @DeleteMapping("/{id}")
    public Result<Void> deleteKbDocument(@PathVariable("id") Long id) {
        log.info("删除知识库文档 id={}", id);
        kbDocumentService.deleteKbDocument(id);
        return Result.success();
    }

    /**
     * 分页查询知识库文档，并按可选状态筛选；页码和每页条数会被限制在有效范围内。
     *
     * @param pageNum 页码，小于 1 时修正为 1
     * @param pageSize 每页条数，最大 50，小于 1 时修正为 20
     * @param status 文档处理状态筛选条件，可为空
     * @param keyword 可选搜索关键词，匹配标题、文件名或正文，最长 100 字符
     * @return 分页文档列表
     */
    @GetMapping()
    public Result<PageResult<KbDocumentResponse>> getKbList(
            @RequestParam(required = false, defaultValue = "1", name = "pageNum") int pageNum,
            @RequestParam(required = false, defaultValue = "20", name = "pageSize") int pageSize,
            @RequestParam(required = false, name = "status") String status,
            @RequestParam(required = false, name = "keyword") @Size(max = 100, message = "搜索关键词最长 100 字符") String keyword) {
        if (pageNum < 1) {
            log.warn("页码不能小于1");
            pageNum = 1;
        }
        if (pageSize > 50) {
            log.warn("每页不能超过50条");
            pageSize = 50;
        }
        if (pageSize < 1) {
            log.warn("每页条数不能小于1");
            pageSize = 20;
        }
        return Result.success(kbDocumentService.getKbList(pageNum, pageSize, status, keyword));
    }

}
