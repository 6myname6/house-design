package com.housedesign.Service;

import org.springframework.web.multipart.MultipartFile;

import com.housedesign.dto.response.KbDocumentContentResponse;
import com.housedesign.dto.response.KbDocumentCreateResponse;
import com.housedesign.dto.response.KbDocumentResponse;
import com.housedesign.dto.response.PageResult;

/**
 * 知识库文档管理服务。
 *
 * <p>负责文档录入、可见范围内的详情与分页查询，以及上传者本人执行的重建索引和删除；
 * 耗时的解析、切块与向量化由 {@link KbIngestService} 异步完成。</p>
 */
public interface KbDocumentService {

    /**
     * 通过上传文件或直接粘贴文本创建知识库文档。
     *
     * <p>两种录入方式只能选择一种；服务会校验大小、计算内容哈希并查重，
     * 元数据以 PENDING 状态落库，事务提交后再投递异步入库任务。</p>
     *
     * @param file 上传的原始文档，与 text 二选一
     * @param text 直接录入的文本，与 file 二选一
     * @param title 文档标题，空白时按文件名或默认标题兜底
     * @param visibility 可见性 PUBLIC 或 PRIVATE，空白时默认 PUBLIC
     * @return 新建文档 ID 与初始处理状态
     */
    KbDocumentCreateResponse createKbDocument(MultipartFile file, String text, String title, String visibility);

    /**
     * 查询单个知识库文档详情。
     *
     * <p>公开文档可由登录用户查看；私有文档仅上传者本人可见，无权访问时按不存在处理。</p>
     *
     * @param id 文档 ID
     * @return 文档元数据、处理状态及错误信息
     */
    KbDocumentResponse getKbDetail(Long id);

    /**
     * 查询知识库文档完整内容详情。
     *
     * <p>可见性规则与文档详情一致：公开文档可由登录用户查看，私有文档仅上传者本人可见，
     * 无权访问时按不存在处理。TEXT 来源返回原始录入正文，文件来源由当前版本有效分块拼接。</p>
     *
     * @param id 文档 ID
     * @return 文档元数据与完整正文
     */
    KbDocumentContentResponse getKbDocumentContent(Long id);

    /**
     * 分页查询当前用户可见的知识库文档。
     *
     * <p>结果包含公开文档和当前用户自己上传的私有文档，可按处理状态过滤，
     * 也可按关键词匹配标题、文件名或正文内容，按文档 ID 倒序排列。</p>
     *
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param status 可选的处理状态过滤值，空白表示不过滤
     * @param keyword 可选的关键词，空白表示不过滤；最长 100 字符
     * @return 文档分页数据及总记录数
     */
    PageResult<KbDocumentResponse> getKbList(int pageNum, int pageSize, String status, String keyword);

    /**
     * 重建文档索引。
     *
     * <p>仅上传者本人可操作；通过版本号和状态 CAS 将文档重新置为 PENDING，
     * 事务提交后再次执行解析、切块和向量化，适用于失败重试或分块策略调整后的刷新。</p>
     *
     * @param id 文档 ID
     * @return 重建后的文档状态与版本信息
     */
    KbDocumentResponse reindexKbDocument(Long id);

    /**
     * 删除知识库文档及其索引数据。
     *
     * <p>仅上传者本人可操作，系统内置文档和处于入库中间态的文档不允许删除；
     * 删除过程依次清理 PG 向量、MySQL 分块和文档元数据。</p>
     *
     * @param id 文档 ID
     */
    void deleteKbDocument(Long id);

}
