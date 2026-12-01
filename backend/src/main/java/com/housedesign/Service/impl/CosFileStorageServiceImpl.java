package com.housedesign.Service.impl;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import com.qcloud.cos.COSClient;
import com.qcloud.cos.ClientConfig;
import com.qcloud.cos.auth.BasicCOSCredentials;
import com.qcloud.cos.auth.COSCredentials;
import com.qcloud.cos.exception.CosClientException;
import com.qcloud.cos.exception.CosServiceException;
import com.qcloud.cos.http.HttpProtocol;
import com.qcloud.cos.model.ObjectMetadata;
import com.qcloud.cos.region.Region;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 腾讯云 COS 存储实现（系统唯一的文件存储后端，无条件装配）。
 *
 * 文件不落服务器磁盘，而是 putObject 到 Bucket，
 * 返回 https://{bucket}.cos.{region}.myqcloud.com/{dir}/{uuid}.{ext} 这样的公网地址。
 * 多实例部署无需共享磁盘，图片可走 CDN、不占应用服务器带宽。
 *
 * 密钥通过环境变量 TENCENTCLOUD_SECRET_ID / TENCENTCLOUD_SECRET_KEY 注入；
 * 缺失时在启动期 fail-fast，绝不静默退化为本地磁盘存储。
 */
@Service
@Slf4j
public class CosFileStorageServiceImpl extends AbstractFileStorageService {

    public CosFileStorageServiceImpl(
            @Value("${app.storage.max-download-bytes:20971520}") long maxDownloadBytes) {
        super(maxDownloadBytes);
    }

    /** 存储桶所在地域，SDK 据此拼出 https://{bucket}.cos.{region}.myqcloud.com */
    @Value("${app.storage.cos.region}")
    private String region;

    @Value("${app.storage.cos.bucket}")
    private String bucket;

    @Value("${app.storage.cos.public-base-url}")
    private String publicBaseUrl;

    @Value("${app.storage.cos.secret-id}")
    private String secretId;

    @Value("${app.storage.cos.secret-key}")
    private String secretKey;

    // COSClient 是线程安全的，全应用共用一个实例即可（内部维护 HTTP 连接池，切勿每次上传 new 一个）
    private COSClient cosClient;

    /**
     * 启动即建连：密钥没配就直接启动失败，避免等到用户上传时才报错（fail-fast）。
     */
    @PostConstruct
    void init() {
        if (!StringUtils.hasText(secretId) || !StringUtils.hasText(secretKey)) {
            throw new IllegalStateException(
                    "缺少 COS 密钥，请注入环境变量 TENCENTCLOUD_SECRET_ID / TENCENTCLOUD_SECRET_KEY");
        }
        COSCredentials credentials = new BasicCOSCredentials(secretId, secretKey);
        ClientConfig clientConfig = new ClientConfig(new Region(region));
        // 公网访问一律走 HTTPS，避免浏览器在 HTTPS 页面里把 http 图片按混合内容拦掉
        clientConfig.setHttpProtocol(HttpProtocol.https);
        cosClient = new COSClient(credentials, clientConfig);
        log.info("COS 存储已启用：region={}, bucket={}", region, bucket);
    }

    /** 容器关闭时释放连接池，否则进程退出前会有一批连接悬挂 */
    @PreDestroy
    void destroy() {
        if (cosClient != null) {
            cosClient.shutdown();
            log.info("COS 客户端已关闭");
        }
    }

    @Override
    public String upload(MultipartFile file, String dir) {
        // 1.校验扩展名 + UUID 重命名（复用基类规则）
        String original = file.getOriginalFilename();
        String storedName = buildStoredName(original);
        // 2.Object Key：COS 里没有"目录"，dir/ 只是 key 的前缀，控制台会按 / 展示成文件夹
        String key = dir + "/" + storedName;

        try (InputStream in = file.getInputStream()) {
            cosClient.putObject(bucket, key, in, buildMetadata(storedName, file.getSize()));
        } catch (Exception e) {
            log.error("COS 上传失败：{}", original, e);
            throw new IllegalStateException("文件上传失败，请稍后重试", e);
        }

        String url = publicBaseUrl + "/" + key;
        log.info("文件上传成功：{}->{}", original, url);
        return url;
    }

    @Override
    public String downloadFromUrl(String url, String dir) {
        // 1.把外部链接（AI 出图的临时地址）下载成字节
        byte[] bytes = downloadBytes(url);

        // 2.从 URL 最后一段取扩展名并做白名单校验，再 UUID 重命名
        String storedName = buildStoredName(fileNameFromUrl(url));
        String key = dir + "/" + storedName;

        try {
            cosClient.putObject(bucket, key, new ByteArrayInputStream(bytes),
                    buildMetadata(storedName, bytes.length));
        } catch (CosServiceException e) {
            // 服务端返回了错误码（无权限/桶不存在/限流）
            log.error("外部图片转存 COS 失败:{}，错误码={}", url, e.getErrorCode(), e);
            throw new IllegalStateException("AI生图下载失败,请稍后重试");
        } catch (CosClientException e) {
            // 网络层失败（连接超时/DNS/签名重试耗尽）
            log.error("外部图片转存 COS 网络异常:{}", url, e);
            throw new IllegalStateException("AI生图下载失败,请稍后重试");
        }

        String publicUrl = publicBaseUrl + "/" + key;
        log.info("外部图片持久化成功:{}->{}", url, publicUrl);
        return publicUrl;
    }

    /**
     * 组装对象元信息。
     *
     * contentLength 必须显式设置：用 InputStream 上传时 SDK 无法预知长度，
     * 不设置会退化成 chunked 传输，部分场景（大图）容易失败。
     */
    private ObjectMetadata buildMetadata(String storedName, long contentLength) {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(contentLength);
        // 不设 Content-Type，浏览器/前端 <img> 会把它当附件下载
        metadata.setContentType(contentTypeOf(storedName));
        // 文件名是 UUID，内容永不变更 -> 可以放心长缓存，省流量
        metadata.setCacheControl("public, max-age=31536000");
        return metadata;
    }

    /**
     * (non-Javadoc)
     * 针对‘知识库文档’上传文件（复用upload）
     *
     * @see com.housedesign.Service.FileStorageService#uploadDocument(org.springframework.web.multipart.MultipartFile,
     *      java.lang.String)
     */
    @Override
    public String uploadDocument(MultipartFile file, String dir) {
        // 1.校验扩展名 + UUID 重命名（复用基类规则）
        String original = file.getOriginalFilename();
        String storedName = documentBuildStoredName(original);
        // 2.Object Key：COS 里没有"目录"，dir/ 只是 key 的前缀，控制台会按 / 展示成文件夹
        String key = dir + "/" + storedName;

        try (InputStream in = file.getInputStream()) {
            cosClient.putObject(bucket, key, in, buildMetadata(storedName, file.getSize()));
        } catch (Exception e) {
            log.error("COS 上传失败：{}", original, e);
            throw new IllegalStateException("文件上传失败，请稍后重试", e);
        }

        String url = publicBaseUrl + "/" + key;
        log.info("文件上传成功：{}->{}", original, url);
        return url;
    }

    @Override
    public byte[] downloadDocument(String url) {
        return downloadDocumentBytes(url);
    }
}
