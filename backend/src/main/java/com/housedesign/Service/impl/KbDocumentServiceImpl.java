package com.housedesign.Service.impl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.FileStorageService;
import com.housedesign.Service.KbDocumentService;
import com.housedesign.Service.KbIngestService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.common.kb.KbVectorStore;
import com.housedesign.dto.response.KbDocumentContentResponse;
import com.housedesign.dto.response.KbDocumentCreateResponse;
import com.housedesign.dto.response.KbDocumentResponse;
import com.housedesign.dto.response.PageResult;
import com.housedesign.entity.KbChunk;
import com.housedesign.entity.KbDocument;
import com.housedesign.entity.KbDocumentStatus;
import com.housedesign.entity.KbSourceType;
import com.housedesign.entity.KbVisibility;
import com.housedesign.mapper.KbChunkMapper;
import com.housedesign.mapper.KbDocumentMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 知识库文档管理实现。
 *
 * <p>
 * 负责文档或文本录入、状态查询、重建索引与删除；解析、切块与向量化由异步入库链路推进，
 * 避免耗时的外部调用长期占用 HTTP 请求线程。
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbDocumentServiceImpl implements KbDocumentService {

    /** 单文件大小上限 20MB，与图片上传口径一致 */
    private static final long MAX_FILE_BYTES = 20L * 1024 * 1024;

    /** 入库中间态：这些状态下任务仍在线程池里，删除或重建会产生孤儿数据 */
    private static final List<KbDocumentStatus> INGESTING_STATUSES = List.of(
            KbDocumentStatus.PENDING, KbDocumentStatus.PARSING, KbDocumentStatus.INDEXING);

    /** 搜索关键词最大长度，与接口文档约定一致 */
    private static final int MAX_KEYWORD_LENGTH = 100;

    /** 文档元数据 Mapper，负责创建、查询、状态 CAS 和删除。 */
    private final KbDocumentMapper kbDocumentMapper;
    /** 入库编排服务：文档创建事务提交后触发异步解析/切块/向量化。 */
    private final KbIngestService kbIngestService;
    /** 文件存储服务，负责 FILE 来源文档上传并提供后续回源地址。 */
    private final FileStorageService fileStorageService;
    /** 分块表：删除文档时同步清理正文。 */
    private final KbChunkMapper kbChunkMapper;
    /** 向量库：删除文档时同步清理 PG 向量 */
    private final KbVectorStore kbVectorStore;

    // ==================== 私有方法 ====================

    /**
     * 判断字符串是否为 null 或仅包含空白字符。
     *
     * @param value 待判断字符串
     * @return 为 null 或空白时返回 true
     */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 计算文档内容的 SHA-256 指纹，并转换为 64 位小写十六进制字符串。
     *
     * @param bytes 文档原始字节或文本 UTF-8 字节
     * @return 内容哈希值
     */
    private String sha256Hex(byte[] bytes) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(64);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("jdk不支持SHA-256", e);
        }
    }

    /**
     * 在当前用户可见范围内检查相同内容指纹的有效文档是否已存在。
     *
     * <p>他人的私有文档不参与查重，FAILED 文档也不阻塞重新上传。</p>
     *
     * @param checksum 文档内容 SHA-256 指纹
     * @param userId 当前用户 ID
     * @throws BusinessException 存在内容相同且非 FAILED 的可见文档时返回 409
     */
    private void assertNotDuplicate(String checksum, Long userId) {
        Long dup = kbDocumentMapper.selectCount(
                new LambdaQueryWrapper<KbDocument>()
                        .eq(KbDocument::getChecksum, checksum)
                        .ne(KbDocument::getStatus, KbDocumentStatus.FAILED)
                        .and(w -> w.eq(KbDocument::getVisibility, KbVisibility.PUBLIC)
                                .or()
                                .eq(KbDocument::getOwnerUserId, userId)));
        if (dup != null && dup > 0) {
            throw new BusinessException(409, "已存在内容相同的文档，无需重复上传");
        }
    }

    /**
     * 将可见性参数转换为枚举，空白时默认 PUBLIC。
     *
     * @param visibility 前端传入的 PUBLIC/PRIVATE，忽略首尾空白和大小写
     * @return 文档可见性枚举
     * @throws BusinessException 参数不是支持的可见性值时返回 400
     */
    private KbVisibility parseVisibility(String visibility) {
        if (isBlank(visibility)) {
            return KbVisibility.PUBLIC;
        }
        try {
            return KbVisibility.valueOf(visibility.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(400, "可见性参数不合法，仅支持 PUBLIC 或 PRIVATE");
        }
    }

    /**
     * 将列表查询的状态过滤参数转换为文档状态枚举。
     *
     * @param status 状态字符串，忽略首尾空白和大小写
     * @return 文档处理状态
     * @throws BusinessException 状态值不受支持时返回 400
     */
    private KbDocumentStatus parseStatus(String status) {
        try {
            return KbDocumentStatus.valueOf(status.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(400, "状态参数不合法");
        }
    }

    /**
     * 提取文件名的小写扩展名，供文档解析器选择解析方式。
     *
     * @param fileName 原始文件名
     * @return 不含点的小写扩展名；文件名为空、无点或以点结尾时返回 null
     */
    private String extOf(String fileName) {
        if (isBlank(fileName)) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        return (dot < 0 || dot == fileName.length() - 1) ? null : fileName.substring(dot + 1).toLowerCase();
    }

    /**
     * 去掉文件名最后一个扩展名，用于生成默认文档标题。
     *
     * @param fileName 原始文件名
     * @return 不含扩展名的文件名；文件名为空时返回 null，点位于首位或无扩展名时返回原名
     */
    private String stripExt(String fileName) {
        if (isBlank(fileName)) {
            return null;
        }
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /**
     * 加载可管理文档并校验权限。
     *
     * <p>
     * 只有上传者本人可以重建/删除：系统内置语料（owner 为空）一律拒绝，
     * 他人的私有文档按 404 处理，不暴露“文档是否存在”。
     * </p>
     *
     * @param id 文档 ID
     * @return 已通过权限校验的文档实体
     * @throws BusinessException 文档不存在或他人所有时返回 404；系统内置文档返回 403
     */
    private KbDocument loadManageable(Long id) {
        Long userId = UserContext.getUserId();
        KbDocument doc = kbDocumentMapper.selectById(id);
        if (doc == null) {
            throw new BusinessException(404, "文档不存在");
        }
        Long owner = doc.getOwnerUserId();
        if (owner == null) {
            throw new BusinessException(403, "系统内置知识库文档不支持该操作");
        }
        if (!owner.equals(userId)) {
            throw new BusinessException(404, "文档不存在");
        }
        return doc;
    }

    /**
     * 拒绝在入库中间态执行重建或删除：任务仍在跑，此时清数据会留下孤儿分块/向量。
     *
     * @param doc 文档实体
     * @throws BusinessException 文档处于 PENDING/PARSING/INDEXING 时返回 409
     */
    private void assertNotIngesting(KbDocument doc) {
        if (INGESTING_STATUSES.contains(doc.getStatus())) {
            throw new BusinessException(409, "文档正在入库，请稍后再试");
        }
    }

    /**
     * 将文档实体转换为响应体；刻意不返回 checksum 与 ossUrl 等内部字段。
     *
     * @param doc 文档实体
     * @return 前端所需的文档状态、版本、分块数和错误信息
     */
    private KbDocumentResponse toResponse(KbDocument doc) {
        KbDocumentResponse response = new KbDocumentResponse();
        response.setId(doc.getId());
        response.setTitle(doc.getTitle());
        response.setSourceType(doc.getSourceType());
        response.setFileName(doc.getFileName());
        response.setVisibility(doc.getVisibility());
        response.setStatus(doc.getStatus());
        response.setErrorMessage(doc.getErrorMessage());
        response.setVersion(doc.getVersion());
        response.setChunkCount(doc.getChunkCount());
        response.setCreatedAt(doc.getCreatedAt());
        return response;
    }

    /**
     * 加载当前用户有权查看的文档。
     *
     * <p>公开文档所有登录用户可见；私有文档仅上传者本人可见，无权访问时统一按 404 处理。</p>
     *
     * @param id 文档 ID
     * @return 文档实体
     * @throws BusinessException 文档不存在或无权访问私有文档时返回 404
     */
    private KbDocument loadVisibleDocument(Long id) {
        Long userId = UserContext.getUserId();
        KbDocument doc = kbDocumentMapper.selectById(id);
        if (doc == null) {
            throw new BusinessException(404, "文档不存在");
        }
        // 无权访问私有文档时同样返回 404，不暴露该文档是否存在
        if (doc.getVisibility() == KbVisibility.PRIVATE && !userId.equals(doc.getOwnerUserId())) {
            throw new BusinessException(404, "文档不存在");
        }
        return doc;
    }

    /**
     * 从当前版本的有效分块按顺序拼接文档正文，并保留章节标题。
     *
     * @param doc 文档实体
     * @return 拼接后的正文；当前版本没有有效分块时返回 null
     */
    private String assembleContentFromChunks(KbDocument doc) {
        int version = doc.getVersion() == null ? 1 : doc.getVersion();
        List<KbChunk> chunks = kbChunkMapper.selectList(
                new LambdaQueryWrapper<KbChunk>()
                        .eq(KbChunk::getDocumentId, doc.getId())
                        .eq(KbChunk::getVersion, version)
                        .eq(KbChunk::getIsActive, true)
                        .orderByAsc(KbChunk::getChunkNo));
        if (chunks.isEmpty()) {
            return null;
        }
        StringBuilder content = new StringBuilder();
        String lastHeading = null;
        for (KbChunk chunk : chunks) {
            String renderedHeading = isBlank(chunk.getHeading()) ? null : chunk.getHeading();
            if (renderedHeading != null && !renderedHeading.equals(lastHeading)) {
                if (content.length() > 0) {
                    content.append("\n\n");
                }
                content.append("## ").append(renderedHeading);
            }
            lastHeading = renderedHeading;
            if (!isBlank(chunk.getContent())) {
                if (content.length() > 0) {
                    content.append("\n\n");
                }
                content.append(chunk.getContent());
            }
        }
        return content.length() == 0 ? null : content.toString();
    }

    // ==================== 接口实现 ====================

    /**
     * 校验单一录入方式、文件大小和内容哈希，上传 FILE 文档并创建 PENDING 元数据。
     *
     * <p>方法处于 Spring 事务中；异步入库任务通过事务同步回调在提交后投递，避免工作线程查不到记录。
     * 文件上传属于外部 COS IO，不随 MySQL 事务回滚。</p>
     *
     * @param file 上传文件，与 text 二选一
     * @param text 直接录入文本，与 file 二选一
     * @param title 可选标题，空白时按文件名或默认名称生成
     * @param visibility 可见性，空白默认 PUBLIC
     * @return 新文档 ID 和 PENDING 状态
     * @throws BusinessException 录入方式、文件大小、内容为空或可见性不合法时返回 400；
     *         内容重复时返回 409；读取上传文件失败时返回 500
     */
    @Override
    @Transactional
    public KbDocumentCreateResponse createKbDocument(MultipartFile file, String text, String title, String visibility) {
        // 文档/文本校验：Service 也可能被其他调用方直接调用，不能只靠 Controller 把关
        boolean hasFile = file != null && !file.isEmpty();
        boolean hasText = text != null && !text.isBlank();

        if (!hasFile && !hasText) {
            throw new BusinessException(400, "请上传文件或填写文本内容");
        }
        if (hasFile && hasText) {
            throw new BusinessException(400, "文件与文本只能选择一种录入方式");
        }

        Long userId = UserContext.getUserId();
        KbVisibility resolvedVisibility = parseVisibility(visibility);

        String checksum;
        KbSourceType sourceType;
        String fileName = null;
        String fileExt = null;
        String rawContent = null; // 仅 TEXT 来源有值，作为异步切块的输入
        String resolvedTitle;

        if (hasFile) {
            if (file.getSize() > MAX_FILE_BYTES) {
                throw new BusinessException(400, "文件大小不能超过 20MB");
            }
            byte[] fileBytes;
            try {
                fileBytes = file.getBytes();
            } catch (IOException e) {
                throw new BusinessException(500, "读取上传文件失败");
            }
            if (fileBytes.length == 0) {
                throw new BusinessException(400, "上传文件内容为空");
            }
            // 内容算哈希
            checksum = sha256Hex(fileBytes);

            fileName = file.getOriginalFilename();
            fileExt = extOf(fileName);
            sourceType = KbSourceType.FILE;
            resolvedTitle = isBlank(title) ? stripExt(fileName) : title.trim();
            if (isBlank(resolvedTitle)) {
                resolvedTitle = "未命名文档";
            }
        } else {
            rawContent = text.trim();
            checksum = sha256Hex(rawContent.getBytes(StandardCharsets.UTF_8));
            sourceType = KbSourceType.TEXT;
            resolvedTitle = isBlank(title) ? "未命名文本" : title.trim();
        }

        // 查重
        assertNotDuplicate(checksum, userId);

        // 组装实体
        KbDocument doc = new KbDocument();
        doc.setTitle(resolvedTitle);
        doc.setSourceType(sourceType);
        doc.setFileName(fileName);
        doc.setFileExt(fileExt);
        doc.setRawContent(rawContent);
        doc.setChecksum(checksum);
        if (sourceType == KbSourceType.FILE) {
            doc.setOssUrl(fileStorageService.uploadDocument(file, "kb"));
        }
        doc.setVisibility(resolvedVisibility);
        // 无论公开还是私有都记录上传者：公开只影响"谁能检索"，不影响"谁能管理"
        doc.setOwnerUserId(userId);
        doc.setStatus(KbDocumentStatus.PENDING);
        doc.setVersion(1);
        doc.setChunkCount(0);

        kbDocumentMapper.insert(doc);
        // 等事务提交后再投递异步任务：否则线程可能先于提交查不到这条记录，
        // CAS 领取会返回 0，文档永远停在 PENDING
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    /** 在文档元数据事务提交后投递异步入库任务，避免读取不到未提交记录。 */
                    public void afterCommit() {
                        kbIngestService.submit(doc.getId());
                    }
                });

        log.info("知识库文档已创建 id={}, title={}, sourceType={}, visibility={}",
                doc.getId(), doc.getTitle(), sourceType, resolvedVisibility);
        return new KbDocumentCreateResponse(doc.getId(), doc.getStatus());
    }

    /**
     * 查询公开或当前用户自己的私有文档详情。
     *
     * @param id 文档 ID
     * @return 文档详情
     * @throws BusinessException 文档不存在，或私有文档不属于当前用户时返回 404
     */
    @Override
    public KbDocumentResponse getKbDetail(Long id) {
        return toResponse(loadVisibleDocument(id));
    }

    /**
     * 查询文档内容详情：优先返回原始录入正文，文件来源则由当前版本有效分块拼接。
     *
     * @param id 文档 ID
     * @return 文档元数据与完整正文
     * @throws BusinessException 文档不存在或无权访问私有文档时返回 404
     */
    @Override
    public KbDocumentContentResponse getKbDocumentContent(Long id) {
        KbDocument doc = loadVisibleDocument(id);
        String content = doc.getRawContent();
        if (isBlank(content)) {
            content = assembleContentFromChunks(doc);
        }
        KbDocumentContentResponse response = new KbDocumentContentResponse();
        response.setId(doc.getId());
        response.setTitle(doc.getTitle());
        response.setSourceType(doc.getSourceType());
        response.setFileName(doc.getFileName());
        response.setVisibility(doc.getVisibility());
        response.setStatus(doc.getStatus());
        response.setErrorMessage(doc.getErrorMessage());
        response.setVersion(doc.getVersion());
        response.setChunkCount(doc.getChunkCount());
        response.setCreatedAt(doc.getCreatedAt());
        response.setContent(content);
        return response;
    }

    /**
     * 分页查询公开文档和当前用户自己的文档，可按状态和关键词过滤并按 ID 倒序排列。
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param status 可选状态过滤值，空白表示不过滤
     * @param keyword 可选关键词，匹配标题、文件名、原始正文或当前版本有效分块正文；空白表示不过滤
     * @return 当前页文档响应及总数
     * @throws BusinessException status 非空白但不是合法状态、或关键词超长时返回 400
     */
    @Override
    public PageResult<KbDocumentResponse> getKbList(int pageNum, int pageSize, String status, String keyword) {
        Long userId = UserContext.getUserId();
        String kw = isBlank(keyword) ? null : keyword.trim();
        if (kw != null && kw.length() > MAX_KEYWORD_LENGTH) {
            throw new BusinessException(400, "搜索关键词最长 " + MAX_KEYWORD_LENGTH + " 字符");
        }

        LambdaQueryWrapper<KbDocument> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(q -> q.eq(KbDocument::getVisibility, KbVisibility.PUBLIC)
                .or()
                .eq(KbDocument::getOwnerUserId, userId));
        if (!isBlank(status)) {
            wrapper.eq(KbDocument::getStatus, parseStatus(status));
        }
        if (kw != null) {
            wrapper.apply("(title LIKE CONCAT('%', {0}, '%') OR file_name LIKE CONCAT('%', {1}, '%') "
                    + "OR raw_content LIKE CONCAT('%', {2}, '%') OR EXISTS ("
                    + "SELECT 1 FROM t_kb_chunk c WHERE c.document_id = t_kb_document.id "
                    + "AND c.version = t_kb_document.version AND c.is_active = 1 "
                    + "AND c.content LIKE CONCAT('%', {3}, '%')))", kw, kw, kw, kw);
        }
        wrapper.orderByDesc(KbDocument::getId);

        Page<KbDocument> page = new Page<>(pageNum, pageSize);
        Page<KbDocument> result = kbDocumentMapper.selectPage(page, wrapper);

        List<KbDocumentResponse> records = result.getRecords().stream().map(this::toResponse).toList();
        return new PageResult<>(result.getTotal(), records);
    }

    /**
     * 校验管理权限和状态后，以版本号 CAS 将文档重新置为 PENDING，并在事务提交后投递入库任务。
     *
     * @param id 文档 ID
     * @return 重新查询得到的文档状态和版本信息
     * @throws BusinessException 无权操作、处于入库中间态时抛出对应业务异常；
     *         版本或状态已被并发修改导致 CAS 失败时返回 409
     */
    @Override
    @Transactional
    public KbDocumentResponse reindexKbDocument(Long id) {
        KbDocument doc = loadManageable(id);
        // 中间态拒绝：任务还在跑，再提交一份只会争抢同一份分块数据
        assertNotIngesting(doc);

        int currentVersion = doc.getVersion() == null ? 1 : doc.getVersion();
        int nextVersion = currentVersion + 1;
        // CAS：只有版本号和状态都没被别人改过才推进，防止并发重建产生两条任务
        int updated = kbDocumentMapper.update(null,
                new LambdaUpdateWrapper<KbDocument>()
                        .eq(KbDocument::getId, id)
                        .eq(KbDocument::getVersion, currentVersion)
                        .eq(KbDocument::getStatus, doc.getStatus())
                        .set(KbDocument::getVersion, nextVersion)
                        .set(KbDocument::getStatus, KbDocumentStatus.PENDING)
                        .set(KbDocument::getErrorMessage, null)
                        .set(KbDocument::getChunkCount, 0)
                        .set(KbDocument::getUpdatedAt, LocalDateTime.now()));
        if (updated == 0) {
            throw new BusinessException(409, "文档状态已变化，请刷新后重试");
        }
        // 与创建一致：等事务提交后再投递，否则异步线程可能查不到新版本号
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    /** 在版本和状态更新提交后触发重建任务，确保异步线程读取到新版本。 */
                    public void afterCommit() {
                        kbIngestService.submit(id);
                    }
                });
        log.info("知识库文档已重新入库 id={}, version={}->{}", id, currentVersion, nextVersion);
        return toResponse(kbDocumentMapper.selectById(id));
    }

    /**
     * 删除本人可管理且未在入库中的文档，依次清理 PG 向量、MySQL 分块和文档元数据。
     *
     * <p>向量库与 MySQL 不在同一事务中，本方法的 Spring 事务只覆盖 MySQL 操作；
     * 先删除向量可避免检索侧继续命中已计划删除的索引。</p>
     *
     * @param id 文档 ID
     * @throws BusinessException 文档不存在、非本人所有、系统内置或正在入库时抛出对应业务异常
     */
    @Override
    @Transactional
    public void deleteKbDocument(Long id) {
        KbDocument doc = loadManageable(id);
        assertNotIngesting(doc);

        // 先清 PG 向量再删 MySQL：向量只是二级索引，留着孤儿行比丢索引更难排查
        kbVectorStore.deleteByDocument(id);
        kbChunkMapper.delete(
                new LambdaQueryWrapper<KbChunk>().eq(KbChunk::getDocumentId, id));
        kbDocumentMapper.deleteById(id);
        log.info("知识库文档已删除 id={}, title={}", id, doc.getTitle());
    }
}
