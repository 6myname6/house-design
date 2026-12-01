package com.housedesign.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.housedesign.Service.FileStorageService;
import com.housedesign.common.GlobalExceptionHandler;

/**
 * 锁定 /api/files/upload 的对外契约（见 docs/接口文档.md 6.1）：
 * ①成功返回 code=200 且 data 为存储层给出的公网 URL；
 * ②空文件返回 code=400 且不触达存储层（历史实现返回 code=0）。
 */
class FileControllerTest {

    private FileStorageService storageService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        storageService = mock(FileStorageService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new FileController(storageService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void uploadsImageAndReturnsPublicUrl() throws Exception {
        when(storageService.upload(any(), eq("uploads")))
                .thenReturn("https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/uploads/a.png");

        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[] { 1, 2, 3 });

        mockMvc.perform(multipart("/api/files/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data")
                        .value("https://housedesign-1510952277.cos.ap-guangzhou.myqcloud.com/uploads/a.png"));
    }

    @Test
    void rejectsEmptyFileWithCode400() throws Exception {
        MockMultipartFile empty = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);

        mockMvc.perform(multipart("/api/files/upload").file(empty))
                // 业务错误按 HTTP 200 + body.code 非 200 返回（接口文档 §2）
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("请选择要上传的图片"));

        verifyNoInteractions(storageService);
    }
}
