package com.housedesign.Service;

import org.springframework.web.multipart.MultipartFile;

/**
 * FileStorageService —— 文件存储抽象。
 *
 * 当前唯一实现为 {@code CosFileStorageServiceImpl}：文件上传到腾讯云 COS，
 * 返回可直接访问的公网 URL，调用方无需关心底层介质。
 */
public interface FileStorageService {
    /**
     * 上传图片文件到指定目录。
     *
     * @param file 前端上传的图片文件，扩展名必须在图片白名单内
     * @param dir 存储子目录，如头像和帖子图使用的 uploads、设计图使用的 designs
     * @return 上传后可公开访问的 URL
     * @throws IllegalArgumentException 图片扩展名不受支持时抛出
     * @throws IllegalStateException 读取文件或对象存储上传失败时抛出
     */
    String upload(MultipartFile file, String dir);

    /**
     * 下载外部 URL 的图片并转存到当前对象存储，生成永久可访问地址。
     *
     * <p>下载时校验响应 Content-Type、内容非空和字节数上限，再按图片扩展名生成新对象名。</p>
     *
     * @param url 外部图片地址，例如 AI 生成结果的临时 URL
     * @param dir 存储子目录，例如效果图使用的 panoramas
     * @return 转存后可公开访问的 URL
     * @throws IllegalArgumentException URL 非法或图片扩展名不受支持时抛出
     * @throws IllegalStateException 下载、内容校验或对象存储上传失败时抛出
     */
    String downloadFromUrl(String url, String dir);

    /**
     * 上传知识库原始文档到指定目录。
     *
     * <p>仅允许 PDF、Word、Markdown、TXT、HTML 等文档扩展名，上传成功后由异步入库链路回源解析。</p>
     *
     * @param file 前端上传的知识库文档
     * @param dir 存储子目录，知识库文档通常使用 kb
     * @return 上传后可公开访问的文档 URL
     * @throws IllegalArgumentException 文档扩展名不受支持时抛出
     * @throws IllegalStateException 读取文件或对象存储上传失败时抛出
     */
    String uploadDocument(MultipartFile file, String dir);

    /**
     * 按公网 URL 回源下载文档原始字节，供知识库文本解析使用。
     *
     * @param url 本系统存储返回的公网文档地址
     * @return 文件字节；超过 app.storage.max-download-bytes 时抛异常
     * @throws IllegalStateException 下载失败、内容为空或超过大小上限时抛出
     */
    byte[] downloadDocument(String url);

}
