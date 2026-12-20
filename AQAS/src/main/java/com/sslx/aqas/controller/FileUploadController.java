package com.sslx.aqas.controller;

import com.sslx.aqas.common.Result;
import com.sslx.aqas.security.SecurityUtils;
import com.sslx.aqas.service.FileUploadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/file")
@RequiredArgsConstructor
public class FileUploadController {

    private final FileUploadService fileUploadService;

    @PostMapping("/upload")
    public Result<?> uploadFile(@RequestParam("file") MultipartFile file) {
        return fileUploadService.uploadFile(SecurityUtils.getCurrentUserId(), file);
    }

    @PostMapping("/parse/{fileId}")
    public Result<?> parseFile(@PathVariable Long fileId) {
        return fileUploadService.parseFile(SecurityUtils.getCurrentUserId(), fileId);
    }

    @GetMapping("/mapping/{fileId}")
    public Result<?> getFieldMapping(@PathVariable Long fileId) {
        return fileUploadService.getFieldMapping(SecurityUtils.getCurrentUserId(), fileId);
    }

    @PostMapping("/confirm-mapping/{fileId}")
    public Result<?> confirmMapping(@PathVariable Long fileId, @RequestBody Object mapping) {
        return fileUploadService.confirmMapping(SecurityUtils.getCurrentUserId(), fileId, mapping);
    }

    @GetMapping("/list")
    public Result<?> listFiles() {
        return fileUploadService.listFiles(SecurityUtils.getCurrentUserId());
    }

    @DeleteMapping("/{fileId}")
    public Result<?> deleteFile(@PathVariable Long fileId) {
        return fileUploadService.deleteFile(SecurityUtils.getCurrentUserId(), fileId);
    }
}
