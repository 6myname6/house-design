package com.housedesign.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.housedesign.Service.FileStorageService;
import com.housedesign.Utils.Result;
import com.housedesign.common.BusinessException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 文件上传入口：只负责收参，扩展名白名单、UUID 重命名、大小上限均由存储层与 multipart 配置负责。
 */
@RequestMapping("/api/files")
@RequiredArgsConstructor
@RestController
@Slf4j
public class FileController {

    /** 文件存储服务，负责校验并上传文件到腾讯云 COS。 */
    private final FileStorageService fileStorageService;

    /**
     * 通用图片上传：转存腾讯云 COS 并返回公网 URL。
     *
     * @param file 图片文件，jpg/jpeg/png/gif/webp，不超过 20MB
     * @return 可直接访问的 COS 公网 URL
     */
    @PostMapping("/upload")
    public Result<String> uploadImage(@RequestParam("file") MultipartFile file) {
        // 空文件挡在存储层之前，避免把空流转给 COS 换回一个 0 字节对象
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的图片");
        }
        log.info("文件开始上传：{}", file.getOriginalFilename());
        return Result.success(fileStorageService.upload(file, "uploads"));
    }
}
