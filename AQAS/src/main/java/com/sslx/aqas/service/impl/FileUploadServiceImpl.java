package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.toolkit.Db;
import com.opencsv.CSVReader;
import com.sslx.aqas.common.Result;
import com.sslx.aqas.common.ResultCode;
import com.sslx.aqas.entity.AirQualityData;
import com.sslx.aqas.entity.FileUpload;
import com.sslx.aqas.mapper.AirQualityDataMapper;
import com.sslx.aqas.mapper.FileUploadMapper;
import com.sslx.aqas.service.FileUploadService;
import com.sslx.aqas.service.SystemConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class FileUploadServiceImpl implements FileUploadService {

    private final FileUploadMapper fileUploadMapper;
    private final AirQualityDataMapper airQualityDataMapper;
    private final SystemConfigService configService;
    private final TransactionTemplate transactionTemplate;

    @Value("${file.upload-dir:uploads}")
    private String uploadDir;

    private static final Map<String, String> FIELD_KEYWORDS = new LinkedHashMap<>();
    static {
        FIELD_KEYWORDS.put("pm25", "pm2.5,pm25,细颗粒物");
        FIELD_KEYWORDS.put("pm10", "pm10,可吸入颗粒物");
        FIELD_KEYWORDS.put("so2", "so2,二氧化硫");
        FIELD_KEYWORDS.put("no2", "no2,二氧化氮");
        FIELD_KEYWORDS.put("o3", "o3,臭氧");
        FIELD_KEYWORDS.put("co", "co,一氧化碳");
        FIELD_KEYWORDS.put("formaldehyde", "甲醛,hcho,formaldehyde");
        FIELD_KEYWORDS.put("tvoc", "tvoc,总挥发有机物");
        FIELD_KEYWORDS.put("temperature", "温度,temperature,temp");
        FIELD_KEYWORDS.put("humidity", "湿度,humidity");
        FIELD_KEYWORDS.put("city", "城市,city,地区,location");
        FIELD_KEYWORDS.put("locationType", "位置类型,location_type,室内,室外,indoor,outdoor");
        FIELD_KEYWORDS.put("sampleTime", "时间,time,日期,date,采样时间");
    }

    @Override
    public Result<?> uploadFile(Long userId, MultipartFile file) {
        if (file.isEmpty()) {
            return Result.fail(ResultCode.BAD_REQUEST, "文件不能为空");
        }

        String originalName = file.getOriginalFilename();
        if (originalName == null) {
            return Result.fail(ResultCode.BAD_REQUEST, "文件名不能为空");
        }

        String ext = originalName.substring(originalName.lastIndexOf(".") + 1).toLowerCase();
        if (!List.of("xlsx", "xls", "csv").contains(ext)) {
            return Result.fail(ResultCode.BAD_REQUEST, "仅支持xlsx、xls、csv格式文件");
        }

        long maxBytes = configService.getInt("upload.maxSize", 5 * 1024 * 1024);
        if (file.getSize() > maxBytes) {
            return Result.fail(ResultCode.BAD_REQUEST,
                    String.format("文件大小不能超过 %dMB", Math.max(1, maxBytes / 1024 / 1024)));
        }

        try {
            // transferTo 收到相对路径时会解析到 Tomcat 的 work 目录，必须转成绝对路径
            Path dirPath = Paths.get(uploadDir).toAbsolutePath();
            if (!Files.exists(dirPath)) {
                Files.createDirectories(dirPath);
            }

            String storedName = UUID.randomUUID() + "." + ext;
            Path filePath = dirPath.resolve(storedName);
            file.transferTo(filePath.toFile());

            FileUpload record = new FileUpload();
            record.setUserId(userId);
            record.setOriginalName(originalName);
            record.setStoredPath(filePath.toString());
            record.setFileSize(file.getSize());
            record.setFileType(ext);
            record.setParseStatus("pending");
            record.setCreatedAt(LocalDateTime.now());
            fileUploadMapper.insert(record);

            Map<String, Object> data = new HashMap<>();
            data.put("fileId", record.getId());
            data.put("originalName", originalName);
            data.put("fileSize", file.getSize());
            data.put("fileType", ext);
            data.put("status", record.getParseStatus());
            return Result.success(data);

        } catch (IOException e) {
            log.error("文件上传失败", e);
            return Result.fail(ResultCode.INTERNAL_ERROR, "文件上传失败: " + e.getMessage());
        }
    }

    @Override
    public Result<?> parseFile(Long userId, Long fileId) {
        FileUpload file = fileUploadMapper.selectById(fileId);
        if (file == null || !file.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "文件不存在");
        }

        file.setParseStatus("parsing");
        fileUploadMapper.updateById(file);

        try {
            List<Map<String, String>> rows = readFileContent(file);
            List<String> headers = rows.isEmpty() ? Collections.emptyList() : new ArrayList<>(rows.get(0).keySet());
            Map<String, Integer> mapping = resolveFieldMapping(file.getFieldMapping(), headers);

            List<AirQualityData> dataList = new ArrayList<>();
            for (Map<String, String> row : rows) {
                AirQualityData data = mapRowToAirQualityData(row, mapping, userId, fileId);
                dataList.add(data);
            }

            boolean hadError = file.getErrorMessage() != null;
            file.setParseStatus("success");
            file.setRowCount(dataList.size());
            Map<String, Integer> mappingJson = new LinkedHashMap<>(mapping);
            file.setFieldMapping(mappingJson);

            // 删除旧行、批量写入与更新状态放入同一事务；异常留在外层 catch 记录 failed 状态
            transactionTemplate.executeWithoutResult(status -> {
                airQualityDataMapper.delete(new LambdaQueryWrapper<AirQualityData>()
                        .eq(AirQualityData::getFileId, fileId));
                // 逐行 insert 在几万行的文件上会拖过前端 60s 超时，必须走批量
                if (!dataList.isEmpty()) {
                    Db.saveBatch(dataList, 500);
                }
                fileUploadMapper.updateById(file);
                if (hadError) {
                    fileUploadMapper.update(null, new LambdaUpdateWrapper<FileUpload>()
                            .eq(FileUpload::getId, fileId)
                            .set(FileUpload::getErrorMessage, null));
                }
            });

            Map<String, Object> result = new HashMap<>();
            result.put("fileId", fileId);
            result.put("rowCount", dataList.size());
            result.put("mapping", mapping);
            result.put("status", "success");
            return Result.success(result);

        } catch (Exception e) {
            log.error("文件解析失败", e);
            file.setParseStatus("failed");
            file.setErrorMessage(e.getMessage());
            fileUploadMapper.updateById(file);
            return Result.fail(ResultCode.INTERNAL_ERROR, "文件解析失败: " + e.getMessage());
        }
    }

    @Override
    public Result<?> getFieldMapping(Long userId, Long fileId) {
        FileUpload file = fileUploadMapper.selectById(fileId);
        if (file == null || !file.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "文件不存在");
        }

        try {
            List<Map<String, String>> rows = readFileContent(file);
            if (rows.isEmpty()) {
                return Result.fail(ResultCode.BAD_REQUEST, "文件内容为空");
            }
            Map<String, Integer> mapping = detectFieldMapping(new ArrayList<>(rows.get(0).keySet()));
            Map<String, Object> result = new HashMap<>();
            result.put("fileId", fileId);
            result.put("headers", rows.get(0).keySet());
            result.put("mapping", mapping);
            result.put("previewRows", rows.subList(0, Math.min(5, rows.size())));
            return Result.success(result);
        } catch (Exception e) {
            return Result.fail(ResultCode.INTERNAL_ERROR, "读取文件失败: " + e.getMessage());
        }
    }

    @Override
    public Result<?> confirmMapping(Long userId, Long fileId, Object mapping) {
        FileUpload file = fileUploadMapper.selectById(fileId);
        if (file == null || !file.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "文件不存在");
        }
        if (!(mapping instanceof Map<?, ?>)) {
            return Result.fail(ResultCode.BAD_REQUEST, "字段映射格式无效，应为字段到列索引的键值对象");
        }
        file.setFieldMapping(mapping);
        fileUploadMapper.updateById(file);
        return Result.success("字段映射确认成功");
    }

    @Override
    public Result<?> listFiles(Long userId) {
        LambdaQueryWrapper<FileUpload> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(FileUpload::getUserId, userId)
               .orderByDesc(FileUpload::getCreatedAt)
               .last("LIMIT 200");
        List<Map<String, Object>> list = fileUploadMapper.selectList(wrapper).stream().map(f -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.getId());
            m.put("originalName", f.getOriginalName());
            m.put("fileType", f.getFileType());
            m.put("fileSize", f.getFileSize());
            m.put("parseStatus", f.getParseStatus());
            m.put("rowCount", f.getRowCount());
            m.put("errorMessage", f.getErrorMessage());
            m.put("fieldMapping", f.getFieldMapping());
            m.put("createdAt", f.getCreatedAt());
            return m;
        }).collect(Collectors.toList());
        return Result.success(list);
    }

    @Override
    public Result<?> deleteFile(Long userId, Long fileId) {
        FileUpload file = fileUploadMapper.selectById(fileId);
        if (file == null || !file.getUserId().equals(userId)) {
            return Result.fail(ResultCode.NOT_FOUND, "文件不存在");
        }

        // FK 是 ON DELETE SET NULL，不先显式删数据行会留下一批 file_id=NULL 的孤儿数据
        airQualityDataMapper.delete(new LambdaQueryWrapper<AirQualityData>()
                .eq(AirQualityData::getFileId, fileId)
                .eq(AirQualityData::getUserId, userId));

        try {
            Files.deleteIfExists(Paths.get(file.getStoredPath()));
        } catch (IOException e) {
            log.warn("删除物理文件失败（不影响记录删除）: path={}, {}", file.getStoredPath(), e.getMessage());
        }

        fileUploadMapper.deleteById(fileId);
        return Result.success("删除成功");
    }

    private List<Map<String, String>> readFileContent(FileUpload file) throws Exception {
        String ext = file.getFileType().toLowerCase();
        if ("csv".equals(ext)) {
            return readCsv(file.getStoredPath());
        } else {
            return readExcel(file.getStoredPath(), ext);
        }
    }

    private List<Map<String, String>> readCsv(String path) throws Exception {
        List<Map<String, String>> result = new ArrayList<>();
        try (CSVReader reader = new CSVReader(new FileReader(path))) {
            String[] headers = reader.readNext();
            if (headers == null) return result;
            for (int i = 0; i < headers.length; i++) {
                headers[i] = headers[i].trim();
            }
            String[] line;
            while ((line = reader.readNext()) != null) {
                Map<String, String> row = new LinkedHashMap<>();
                for (int i = 0; i < headers.length && i < line.length; i++) {
                    row.put(headers[i], line[i].trim());
                }
                result.add(row);
            }
        }
        return result;
    }

    private List<Map<String, String>> readExcel(String path, String ext) throws Exception {
        List<Map<String, String>> result = new ArrayList<>();
        try (FileInputStream fis = new FileInputStream(path);
             Workbook workbook = "xlsx".equals(ext) ? new XSSFWorkbook(fis) : new HSSFWorkbook(fis)) {

            Sheet sheet = workbook.getSheetAt(0);
            Row headerRow = sheet.getRow(0);
            if (headerRow == null) return result;

            List<String> headers = new ArrayList<>();
            for (int i = 0; i < headerRow.getLastCellNum(); i++) {
                Cell cell = headerRow.getCell(i);
                headers.add(cell != null ? getCellValueAsString(cell).trim() : "col_" + i);
            }

            for (int i = 1; i <= sheet.getLastRowNum(); i++) {
                Row row = sheet.getRow(i);
                if (row == null) continue;
                Map<String, String> rowData = new LinkedHashMap<>();
                for (int j = 0; j < headers.size(); j++) {
                    Cell cell = row.getCell(j);
                    rowData.put(headers.get(j), cell != null ? getCellValueAsString(cell).trim() : "");
                }
                result.add(rowData);
            }
        }
        return result;
    }

    private String getCellValueAsString(Cell cell) {
        return switch (cell.getCellType()) {
            case STRING -> cell.getStringCellValue();
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(cell)) {
                    yield cell.getLocalDateTimeCellValue().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                }
                double val = cell.getNumericCellValue();
                if (val == Math.floor(val) && !Double.isInfinite(val)) {
                    yield String.valueOf((long) val);
                }
                yield String.valueOf(val);
            }
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            case FORMULA -> cell.getCellFormula();
            default -> "";
        };
    }

    /** 优先复用用户确认过的字段映射；为空或无合法列索引时回退到关键词自动识别 */
    Map<String, Integer> resolveFieldMapping(Object savedMapping, List<String> headers) {
        if (headers == null || headers.isEmpty()) {
            return Collections.emptyMap();
        }
        if (savedMapping instanceof Map<?, ?> rawMap && !rawMap.isEmpty()) {
            Map<String, Integer> resolved = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                if (!(entry.getKey() instanceof String field) || !FIELD_KEYWORDS.containsKey(field)) {
                    continue;
                }
                Integer idx = parseColumnIndex(entry.getValue());
                if (idx != null && idx >= 0 && idx < headers.size()) {
                    resolved.put(field, idx);
                }
            }
            if (!resolved.isEmpty()) {
                return resolved;
            }
        }
        return detectFieldMapping(headers);
    }

    private Integer parseColumnIndex(Object value) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private Map<String, Integer> detectFieldMapping(List<String> headers) {
        Map<String, Integer> mapping = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : FIELD_KEYWORDS.entrySet()) {
            String fieldName = entry.getKey();
            String[] keywords = entry.getValue().split(",");
            for (int i = 0; i < headers.size(); i++) {
                String header = headers.get(i).toLowerCase();
                for (String kw : keywords) {
                    if (header.contains(kw.toLowerCase())) {
                        mapping.put(fieldName, i);
                        break;
                    }
                }
                if (mapping.containsKey(fieldName)) break;
            }
        }
        return mapping;
    }

    AirQualityData mapRowToAirQualityData(Map<String, String> row, Map<String, Integer> mapping, Long userId, Long fileId) {
        List<String> headers = new ArrayList<>(row.keySet());
        AirQualityData data = new AirQualityData();
        data.setUserId(userId);
        data.setFileId(fileId);
        data.setDataSource("upload");
        data.setDataType("raw");
        data.setLocationType("indoor");
        data.setCreatedAt(LocalDateTime.now());

        for (Map.Entry<String, Integer> entry : mapping.entrySet()) {
            String field = entry.getKey();
            int idx = entry.getValue();
            if (idx >= headers.size()) continue;
            String value = row.get(headers.get(idx));
            if (value == null || value.isEmpty()) continue;

            try {
                switch (field) {
                    case "pm25" -> data.setPm25(new BigDecimal(value));
                    case "pm10" -> data.setPm10(new BigDecimal(value));
                    case "so2" -> data.setSo2(new BigDecimal(value));
                    case "no2" -> data.setNo2(new BigDecimal(value));
                    case "o3" -> data.setO3(new BigDecimal(value));
                    case "co" -> data.setCo(new BigDecimal(value));
                    case "formaldehyde" -> data.setFormaldehyde(new BigDecimal(value));
                    case "tvoc" -> data.setTvoc(new BigDecimal(value));
                    case "temperature" -> data.setTemperature(new BigDecimal(value));
                    case "humidity" -> data.setHumidity(new BigDecimal(value));
                    case "city" -> data.setCity(value);
                    case "locationType" -> {
                        // 必须先判室外/outdoor，"室外"本身包含"室"字
                        String lower = value.toLowerCase();
                        if (lower.contains("outdoor") || value.contains("室外") || value.contains("户外")) {
                            data.setLocationType("outdoor");
                        } else if (lower.contains("indoor") || value.contains("室内")) {
                            data.setLocationType("indoor");
                        }
                    }
                    case "sampleTime" -> {
                        try {
                            data.setSampleTime(LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                        } catch (Exception e) {
                            try {
                                data.setSampleTime(LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME));
                            } catch (Exception e2) {
                                log.warn("无法解析时间: {}", value);
                            }
                        }
                    }
                }
            } catch (NumberFormatException e) {
                log.warn("字段{}的值{}无法转换为数字", field, value);
            }
        }

        if (data.getLocationName() == null) {
            data.setLocationName(data.getCity() != null ? data.getCity() : "未知位置");
        }
        if (data.getSampleTime() == null) {
            data.setSampleTime(LocalDateTime.now());
        }

        return data;
    }
}
