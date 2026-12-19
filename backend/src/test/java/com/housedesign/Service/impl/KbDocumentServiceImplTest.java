package com.housedesign.Service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.housedesign.Service.FileStorageService;
import com.housedesign.Service.KbIngestService;
import com.housedesign.Utils.UserContext;
import com.housedesign.common.BusinessException;
import com.housedesign.common.kb.KbVectorStore;
import com.housedesign.dto.response.KbDocumentContentResponse;
import com.housedesign.entity.KbChunk;
import com.housedesign.entity.KbDocument;
import com.housedesign.entity.KbDocumentStatus;
import com.housedesign.entity.KbSourceType;
import com.housedesign.entity.KbVisibility;
import com.housedesign.mapper.KbChunkMapper;
import com.housedesign.mapper.KbDocumentMapper;

/**
 * 知识库文档管理服务单元测试。
 *
 * <p>覆盖文档内容详情组装、私有文档越权 404 与关键词搜索参数校验。</p>
 */
class KbDocumentServiceImplTest {

    /** 当前登录用户测试 ID。 */
    private static final long ME = 100L;
    /** 其他用户测试 ID。 */
    private static final long OTHER = 200L;

    /** 文档 Mapper 模拟对象。 */
    private KbDocumentMapper kbDocumentMapper;
    /** 入库服务模拟对象。 */
    private KbIngestService kbIngestService;
    /** 文件存储服务模拟对象。 */
    private FileStorageService fileStorageService;
    /** 分块 Mapper 模拟对象。 */
    private KbChunkMapper kbChunkMapper;
    /** 向量库模拟对象。 */
    private KbVectorStore kbVectorStore;
    /** 被测文档管理服务。 */
    private KbDocumentServiceImpl kbDocumentService;

    /**
     * 初始化 MyBatis-Plus 实体元数据缓存，供测试中解析 Lambda 条件列名。
     */
    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), KbDocument.class);
    }

    /**
     * 初始化模拟依赖并绑定当前登录用户上下文。
     */
    @BeforeEach
    void setUp() {
        kbDocumentMapper = mock(KbDocumentMapper.class);
        kbIngestService = mock(KbIngestService.class);
        fileStorageService = mock(FileStorageService.class);
        kbChunkMapper = mock(KbChunkMapper.class);
        kbVectorStore = mock(KbVectorStore.class);
        kbDocumentService = new KbDocumentServiceImpl(
                kbDocumentMapper, kbIngestService, fileStorageService, kbChunkMapper, kbVectorStore);
        UserContext.setUserId(ME);
    }

    /**
     * 清理线程上下文，避免影响其他用例。
     */
    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void documentContentReturnsRawContentForTextDocument() {
        KbDocument doc = buildDocument(KbSourceType.TEXT, KbVisibility.PRIVATE, ME);
        doc.setRawContent("原始录入正文");
        when(kbDocumentMapper.selectById(1L)).thenReturn(doc);

        KbDocumentContentResponse response = kbDocumentService.getKbDocumentContent(1L);

        assertEquals("原始录入正文", response.getContent());
        assertEquals("示例文档", response.getTitle());
    }

    @Test
    void documentContentAssemblesActiveChunksForFileDocument() {
        KbDocument doc = buildDocument(KbSourceType.FILE, KbVisibility.PUBLIC, ME);
        doc.setVersion(2);
        when(kbDocumentMapper.selectById(1L)).thenReturn(doc);
        KbChunk first = buildChunk(1, 0, "第一章", "第一段正文");
        KbChunk second = buildChunk(2, 1, "第二章", "第二段正文");
        when(kbChunkMapper.selectList(any())).thenReturn(List.of(first, second));

        KbDocumentContentResponse response = kbDocumentService.getKbDocumentContent(1L);

        assertEquals("## 第一章\n\n第一段正文\n\n## 第二章\n\n第二段正文", response.getContent());
    }

    @Test
    void documentContentReturnsNullBeforeFileChunksExist() {
        KbDocument doc = buildDocument(KbSourceType.FILE, KbVisibility.PUBLIC, ME);
        when(kbDocumentMapper.selectById(1L)).thenReturn(doc);
        when(kbChunkMapper.selectList(any())).thenReturn(List.of());

        KbDocumentContentResponse response = kbDocumentService.getKbDocumentContent(1L);

        assertNull(response.getContent());
    }

    @Test
    void documentContentRejectsOtherUsersPrivateDocumentWith404() {
        KbDocument doc = buildDocument(KbSourceType.TEXT, KbVisibility.PRIVATE, OTHER);
        when(kbDocumentMapper.selectById(1L)).thenReturn(doc);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> kbDocumentService.getKbDocumentContent(1L));

        assertEquals(404, ex.getCode());
    }

    @Test
    void listRejectsTooLongKeywordWith400() {
        String keyword = "关".repeat(101);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> kbDocumentService.getKbList(1, 10, null, keyword));

        assertEquals(400, ex.getCode());
    }

    @Test
    void listAppliesKeywordToTitleFileNameRawContentAndChunks() {
        when(kbDocumentMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<KbDocument> page = invocation.getArgument(0);
            page.setRecords(List.of());
            page.setTotal(0);
            return page;
        });

        kbDocumentService.getKbList(1, 10, null, "北欧风");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<KbDocument>> wrapperCaptor = ArgumentCaptor.forClass(Wrapper.class);
        org.mockito.Mockito.verify(kbDocumentMapper).selectPage(any(), wrapperCaptor.capture());
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapperCaptor.getValue();
        String sql = wrapper.getSqlSegment();
        Map<String, Object> params = wrapper.getParamNameValuePairs();
        assertTrue(sql.contains("raw_content"));
        assertTrue(sql.contains("EXISTS"));
        assertTrue(params.values().stream().anyMatch("北欧风"::equals));
    }

    /**
     * 构造测试用文档实体。
     *
     * @param sourceType 来源类型
     * @param visibility 可见性
     * @param ownerUserId 上传者用户 ID
     * @return 已填充基础字段的文档实体
     */
    private KbDocument buildDocument(KbSourceType sourceType, KbVisibility visibility, Long ownerUserId) {
        KbDocument doc = new KbDocument();
        doc.setId(1L);
        doc.setTitle("示例文档");
        doc.setSourceType(sourceType);
        doc.setVisibility(visibility);
        doc.setOwnerUserId(ownerUserId);
        doc.setStatus(KbDocumentStatus.READY);
        doc.setVersion(1);
        doc.setChunkCount(0);
        return doc;
    }

    /**
     * 构造测试用有效分块实体。
     *
     * @param id 分块 ID
     * @param chunkNo 分块序号
     * @param heading 章节标题
     * @param content 分块正文
     * @return 已填充字段的分块实体
     */
    private KbChunk buildChunk(long id, int chunkNo, String heading, String content) {
        KbChunk chunk = new KbChunk();
        chunk.setId(id);
        chunk.setDocumentId(1L);
        chunk.setVersion(1);
        chunk.setChunkNo(chunkNo);
        chunk.setHeading(heading);
        chunk.setContent(content);
        chunk.setIsActive(true);
        return chunk;
    }
}
