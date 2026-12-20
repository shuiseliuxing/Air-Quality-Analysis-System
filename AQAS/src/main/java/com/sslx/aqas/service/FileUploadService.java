package com.sslx.aqas.service;

import com.sslx.aqas.common.Result;
import org.springframework.web.multipart.MultipartFile;

public interface FileUploadService {

    Result<?> uploadFile(Long userId, MultipartFile file);

    Result<?> parseFile(Long userId, Long fileId);

    Result<?> getFieldMapping(Long userId, Long fileId);

    Result<?> confirmMapping(Long userId, Long fileId, Object mapping);

    Result<?> listFiles(Long userId);

    Result<?> deleteFile(Long userId, Long fileId);
}
