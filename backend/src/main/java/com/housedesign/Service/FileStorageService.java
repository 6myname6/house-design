package com.housedesign.Service;

import org.springframework.web.multipart.MultipartFile;

/**
 * FileStorageService —— 文件存储抽象。
 *
 * 当前唯一实现为 {@code CosFileStorageServiceImpl}：文件上传到腾讯云 COS，
 * 返回可直接访问的公网 URL，调用方无需关心底层介质。
 */
public interface FileStorageService {
    /*
     * 上传文件
     *
     * @param file 前端传来文件
     *
     * @param dir 子目录，如”uploads“ （头像，帖子图），”designs“（设计图）
     *
     * @return 可公开访问的URL
     */
    String upload(MultipartFile file, String dir);

    // 把外部URL的图片转存到本公司存储，返回可公开访问的URL
    String downloadFromUrl(String url, String dir);

    String uploadDocument(MultipartFile file, String dir);

    /**
     * 按公网 URL 回源下载文档原始字节（知识库解析用）。
     *
     * @param url 本系统存储返回的公网地址
     * @return 文件字节；超过 app.storage.max-download-bytes 时抛异常
     */
    byte[] downloadDocument(String url);

}
