package com.sslx.aqas.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.sslx.aqas.entity.KnowledgeBase;
import com.sslx.aqas.entity.RetrievalLog;
import com.sslx.aqas.entity.SystemConfig;
import com.sslx.aqas.mapper.KnowledgeBaseMapper;
import com.sslx.aqas.mapper.SystemConfigMapper;
import com.sslx.aqas.service.KnowledgeService;
import com.sslx.aqas.service.StatsLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.apache.tika.parser.ParseContext;
import org.apache.tika.parser.pdf.PDFParserConfig;
import org.apache.tika.sax.BodyContentHandler;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeServiceImpl implements KnowledgeService {

    /** 百炼 text-embedding-v4 单次请求最多 10 条文本，超了直接返回 400 InvalidParameter */
    private static final int EMBEDDING_BATCH_SIZE = 10;

    private static final int MAX_ERROR_LENGTH = 500;

    /** TokenTextSplitter 默认断句符只有英文 . ? ! ，中文文档必须补上，否则整篇切不开 */
    private static final List<Character> PUNCTUATION_MARKS =
            List.of('。', '？', '！', '；', '\n', '.', '?', '!');

    private static final int OCR_DPI = 300;

    private static final String OCR_LANGUAGES = "chi_sim+eng";

    /** 装了 Tesseract 的机器 PATH 里有；没进 PATH 时用默认安装位置兜底 */
    private static final List<String> TESSERACT_CANDIDATES =
            List.of("tesseract", "C:\\Program Files\\Tesseract-OCR\\tesseract.exe");

    private final VectorStore vectorStore;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final SystemConfigMapper systemConfigMapper;
    private final StatsLogService statsLogService;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void vectorize(Long knowledgeId) {
        KnowledgeBase kb = knowledgeBaseMapper.selectById(knowledgeId);
        if (kb == null) {
            return;
        }
        // 先清掉旧向量，重新向量化时才不会留下重复片段
        deleteVectorsQuietly(knowledgeId);
        try {
            List<Document> chunks = split(kb);
            if (chunks.isEmpty()) {
                // 走到这里说明 Tika 和 OCR 都没抽出内容，不打日志的话失败完全无迹可查
                log.warn("知识文档未抽取到任何文本: id={}, title={}, path={}", knowledgeId, kb.getTitle(), kb.getFilePath());
                fail(knowledgeId, "未能抽取到文本：文件没有文字层，OCR 也未识别出内容（图像模糊、加密或纯图片）");
                return;
            }
            for (int start = 0; start < chunks.size(); start += EMBEDDING_BATCH_SIZE) {
                vectorStore.add(chunks.subList(start, Math.min(start + EMBEDDING_BATCH_SIZE, chunks.size())));
            }
            update(knowledgeId, 1, chunks.size(), null);
            log.info("知识文档向量化完成: id={}, title={}, chunks={}", knowledgeId, kb.getTitle(), chunks.size());
        } catch (Exception e) {
            log.error("知识文档向量化失败: id={}, title={}", knowledgeId, kb.getTitle(), e);
            // 分批写入可能已经完成了一部分，回滚掉避免残留半截向量
            deleteVectorsQuietly(knowledgeId);
            fail(knowledgeId, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        }
    }

    @Override
    public List<Chunk> retrieve(String question) {
        if (question == null || question.isBlank()) {
            return List.of();
        }
        try {
            Map<String, String> config = loadConfig("retrieval.top.k", "retrieval.threshold");
            int topK = parseInt(config.get("retrieval.top.k"), 5);
            double threshold = parseDouble(config.get("retrieval.threshold"), 0.4);
            Set<Long> disabledIds = loadDisabledKnowledgeIds();
            int fetchK = disabledIds.isEmpty() ? topK : Math.min(Math.max(topK * 3, topK + 10), 50);
            List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(question)
                    .topK(fetchK)
                    .similarityThreshold(threshold)
                    .build());
            List<Chunk> chunks = new ArrayList<>(topK);
            List<String> scores = new ArrayList<>(topK);
            Set<Long> hitIds = new LinkedHashSet<>();
            for (Document document : documents) {
                Long kid = extractKnowledgeId(document);
                if (kid != null && disabledIds.contains(kid)) {
                    continue;
                }
                Object title = document.getMetadata().get("title");
                Double score = document.getScore();
                chunks.add(new Chunk(kid, title != null ? title.toString() : "", document.getText(), score));
                scores.add(score != null ? String.format("%.3f", score) : "n/a");
                if (kid != null) hitIds.add(kid);
                if (chunks.size() >= topK) {
                    break;
                }
            }
            // 相似度必须打进日志，否则管理员调 retrieval.threshold 时完全没有依据
            log.info("知识库检索命中 {} 条 (topK={}, threshold={}, 相似度={})", chunks.size(), topK, threshold, scores);
            try {
                RetrievalLog row = new RetrievalLog();
                row.setKnowledgeIds(hitIds.toArray(new Long[0]));
                row.setCreatedAt(LocalDateTime.now());
                statsLogService.logRetrieval(row);
            } catch (Exception ignored) {
            }
            return chunks;
        } catch (Exception e) {
            // 知识库不可用绝不能拖垮对话，退化成没有知识库加成的普通回答
            log.warn("知识库检索失败，本次对话不注入参考资料: {}", e.getMessage());
            return List.of();
        }
    }

    private Long extractKnowledgeId(Document document) {
        Object kid = document.getMetadata().get("knowledge_id");
        if (kid instanceof Number) {
            return ((Number) kid).longValue();
        }
        if (kid != null) {
            try {
                return Long.parseLong(kid.toString().trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    @Override
    public void deleteVectors(Long knowledgeId) {
        vectorStore.delete(new FilterExpressionBuilder().eq("knowledge_id", knowledgeId).build());
    }

    @Override
    public List<ChunkDetail> getChunks(Long knowledgeId) {
        String sql = "SELECT id::text AS id, " +
                "COALESCE((metadata->>'chunk_index')::int, 0) AS chunk_index, " +
                "content " +
                "FROM vector_store " +
                "WHERE (metadata->>'knowledge_id')::bigint = ? " +
                "ORDER BY COALESCE((metadata->>'chunk_index')::int, 0) ASC, id ASC";
        try {
            return jdbcTemplate.query(sql, (rs, rowNum) -> {
                String content = rs.getString("content");
                String safeContent = content != null ? content : "";
                return new ChunkDetail(
                        rs.getString("id"),
                        rs.getInt("chunk_index"),
                        safeContent,
                        safeContent.length()
                );
            }, knowledgeId);
        } catch (Exception e) {
            log.warn("查询知识库分块失败: knowledgeId={}, {}", knowledgeId, e.getMessage());
            return List.of();
        }
    }

    @Override
    public void updateVectorMetadata(Long knowledgeId, String title, String category) {
        String sql = "UPDATE vector_store " +
                "SET metadata = metadata || jsonb_build_object('title', ?, 'category', ?) " +
                "WHERE (metadata->>'knowledge_id')::bigint = ?";
        try {
            jdbcTemplate.update(sql,
                    title != null ? title : "",
                    category != null ? category : "",
                    knowledgeId);
        } catch (Exception e) {
            log.warn("同步更新向量元数据失败: knowledgeId={}, {}", knowledgeId, e.getMessage());
        }
    }

    @Override
    public List<SearchHit> searchTest(String query, Integer topKParam, Double thresholdParam, boolean includeDisabled) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        Map<String, String> config = loadConfig("retrieval.top.k", "retrieval.threshold");
        int defaultTopK = parseInt(config.get("retrieval.top.k"), 5);
        double defaultThreshold = parseDouble(config.get("retrieval.threshold"), 0.4);
        int topK = topKParam != null ? Math.max(1, Math.min(topKParam, 20)) : defaultTopK;
        double threshold = thresholdParam != null ? Math.max(0.0, Math.min(thresholdParam, 1.0)) : defaultThreshold;

        Set<Long> disabledIds = includeDisabled ? Set.of() : loadDisabledKnowledgeIds();
        int fetchK = disabledIds.isEmpty() ? topK : Math.min(Math.max(topK * 3, topK + 10), 50);

        List<Document> documents = vectorStore.similaritySearch(SearchRequest.builder()
                .query(query.trim())
                .topK(fetchK)
                .similarityThreshold(threshold)
                .build());

        Map<Long, KnowledgeBase> kbMap = new HashMap<>();
        List<Long> kids = documents.stream()
                .map(this::extractKnowledgeId)
                .filter(id -> id != null)
                .distinct()
                .toList();
        if (!kids.isEmpty()) {
            for (KnowledgeBase kb : knowledgeBaseMapper.selectBatchIds(kids)) {
                kbMap.put(kb.getId(), kb);
            }
        }

        List<SearchHit> hits = new ArrayList<>(topK);
        for (Document doc : documents) {
            Long kid = extractKnowledgeId(doc);
            if (!includeDisabled && kid != null && disabledIds.contains(kid)) {
                continue;
            }
            KnowledgeBase kb = kid != null ? kbMap.get(kid) : null;
            String title = kb != null ? kb.getTitle()
                    : (doc.getMetadata().get("title") != null ? doc.getMetadata().get("title").toString() : "");
            String category = kb != null ? kb.getCategory()
                    : (doc.getMetadata().get("category") != null ? doc.getMetadata().get("category").toString() : "");
            Boolean enabled = kb != null ? (kb.getEnabled() == null || kb.getEnabled()) : Boolean.TRUE;
            hits.add(new SearchHit(kid, title, category, doc.getScore(), doc.getText(), enabled));
            if (hits.size() >= topK) {
                break;
            }
        }
        return hits;
    }

    private Set<Long> loadDisabledKnowledgeIds() {
        List<KnowledgeBase> rows = knowledgeBaseMapper.selectList(
                new LambdaQueryWrapper<KnowledgeBase>()
                        .select(KnowledgeBase::getId)
                        .eq(KnowledgeBase::getEnabled, false));
        Set<Long> ids = new LinkedHashSet<>();
        for (KnowledgeBase row : rows) {
            if (row.getId() != null) {
                ids.add(row.getId());
            }
        }
        return ids;
    }

    private List<Document> split(KnowledgeBase kb) throws IOException {
        Map<String, String> config = loadConfig("chunk.size");
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(parseInt(config.get("chunk.size"), 500))
                .withMinChunkSizeChars(200)
                .withPunctuationMarks(PUNCTUATION_MARKS)
                .build();
        String text = extractText(kb);
        if (text.isBlank()) {
            return List.of();
        }
        List<Document> raw = List.of(new Document("kb-" + kb.getId(), text, Map.of("source", kb.getFilePath())));

        List<Document> chunks = new ArrayList<>();
        for (Document document : splitter.apply(raw)) {
            // 切块产生的 chunk_index / total_chunks 由 TextSplitter 自己写入，这里只补业务字段
            Map<String, Object> metadata = new HashMap<>(document.getMetadata());
            metadata.put("knowledge_id", kb.getId());
            metadata.put("title", kb.getTitle());
            metadata.put("category", kb.getCategory() != null ? kb.getCategory() : "");
            chunks.add(new Document(document.getId(), document.getText(), metadata));
        }
        return chunks;
    }

    /**
     * 优先走 Tika 的文字层抽取。PDF 必须显式关掉 Tika 的 OCR：装了 tesseract 之后它的 AUTO 策略
     * 会用 eng 语言对无文字层的中文页跑一遍 OCR，产出非空的垃圾文本，反而盖住下面的自有 OCR 回退。
     */
    private String extractText(KnowledgeBase kb) throws IOException {
        Path path = Path.of(kb.getFilePath());
        PDFParserConfig pdfConfig = new PDFParserConfig();
        pdfConfig.setOcrStrategy(PDFParserConfig.OCR_STRATEGY.NO_OCR);
        ParseContext context = new ParseContext();
        context.set(PDFParserConfig.class, pdfConfig);
        BodyContentHandler handler = new BodyContentHandler(-1);
        try (InputStream in = Files.newInputStream(path)) {
            new AutoDetectParser().parse(in, handler, new Metadata(), context);
        } catch (Exception e) {
            throw new IOException("文档解析失败: " + e.getMessage(), e);
        }
        String text = handler.toString();
        if (text.isBlank() && "pdf".equals(kb.getFileType())) {
            log.info("PDF 无文字层，转入 OCR: id={}, path={}", kb.getId(), path);
            text = ocrPdf(path);
        }
        return text;
    }

    private String ocrPdf(Path path) throws IOException {
        long start = System.currentTimeMillis();
        StringBuilder text = new StringBuilder();
        try (PDDocument document = Loader.loadPDF(path.toFile())) {
            PDFRenderer renderer = new PDFRenderer(document);
            int pages = document.getNumberOfPages();
            for (int i = 0; i < pages; i++) {
                Path png = Files.createTempFile("kb-ocr-", ".png");
                try {
                    ImageIO.write(ocrPreprocess(renderer.renderImageWithDPI(i, OCR_DPI)), "png", png.toFile());
                    text.append(runTesseract(png)).append('\n');
                } finally {
                    Files.deleteIfExists(png);
                }
            }
            log.info("PDF OCR 完成: pages={}, chars={}, 耗时={}s",
                    pages, text.length(), (System.currentTimeMillis() - start) / 1000);
        }
        return text.toString();
    }

    /**
     * OCR 预处理，两步，缺一不可（国标官方电子版实测）：
     * 1. 灰度线性拉伸（200→255）：把灰色小字和抗锯齿边缘压向黑端，避免 tesseract 的整页 Otsu
     *    把它们当背景丢掉；同时把浅色水印（灰度>200）推成纯白。不拉伸会整行丢字。
     * 2. 抹掉表格线：暗像素占比超阈值的整行/整列视为横线/竖线抹白。不抹的话三线表会把
     *    tesseract 的版面分析搅乱，限值表整表乱码、数字错位。
     */
    private BufferedImage ocrPreprocess(BufferedImage src) {
        int w = src.getWidth();
        int h = src.getHeight();
        int[][] gray = new int[h][w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int rgb = src.getRGB(x, y);
                int r = (rgb >> 16) & 255;
                int g = (rgb >> 8) & 255;
                int b = rgb & 255;
                gray[y][x] = Math.min(255, ((r * 30 + g * 59 + b * 11) / 100) * 255 / 200);
            }
        }
        for (int y = 0; y < h; y++) {
            int dark = 0;
            for (int x = 0; x < w; x++) {
                if (gray[y][x] < 128) dark++;
            }
            if (dark > w * 0.4) {
                for (int x = 0; x < w; x++) gray[y][x] = 255;
            }
        }
        for (int x = 0; x < w; x++) {
            int dark = 0;
            for (int y = 0; y < h; y++) {
                if (gray[y][x] < 128) dark++;
            }
            if (dark > h * 0.25) {
                for (int y = 0; y < h; y++) gray[y][x] = 255;
            }
        }
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int v = gray[y][x];
                dst.setRGB(x, y, (v << 16) | (v << 8) | v);
            }
        }
        return dst;
    }

    private String runTesseract(Path png) throws IOException {
        IOException missing = null;
        for (String exe : TESSERACT_CANDIDATES) {
            Process process;
            try {
                process = new ProcessBuilder(exe, png.toString(), "stdout", "-l", OCR_LANGUAGES, "--psm", "3").start();
            } catch (IOException e) {
                missing = e;
                continue;
            }
            // 并发异步排空 stdout/stderr，避免 stderr 缓冲写满死锁或阻塞导致 waitFor 超时失效
            AtomicReference<byte[]> outRef = new AtomicReference<>(new byte[0]);
            AtomicReference<byte[]> errRef = new AtomicReference<>(new byte[0]);
            AtomicReference<IOException> ioErrRef = new AtomicReference<>();
            Thread outReader = readStreamAsync(process.getInputStream(), outRef, ioErrRef);
            Thread errReader = readStreamAsync(process.getErrorStream(), errRef, ioErrRef);
            try {
                if (!process.waitFor(5, TimeUnit.MINUTES)) {
                    process.destroyForcibly();
                    outReader.join(5_000);
                    errReader.join(5_000);
                    throw new IOException("tesseract 单页超时: " + exe);
                }
                outReader.join(10_000);
                errReader.join(10_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                process.destroyForcibly();
                throw new IOException("tesseract 被中断", e);
            }
            if (ioErrRef.get() != null) {
                throw ioErrRef.get();
            }
            if (process.exitValue() != 0) {
                throw new IOException("tesseract 退出码 " + process.exitValue()
                        + ": " + new String(errRef.get(), StandardCharsets.UTF_8));
            }
            return new String(outRef.get(), StandardCharsets.UTF_8);
        }
        throw missing != null ? missing
                : new IOException("未找到 tesseract 可执行文件，请安装 Tesseract OCR 及 chi_sim 语言包");
    }

    private Thread readStreamAsync(InputStream in, AtomicReference<byte[]> target, AtomicReference<IOException> errorRef) {
        return Thread.ofVirtual().start(() -> {
            try (InputStream stream = in) {
                target.set(stream.readAllBytes());
            } catch (IOException e) {
                errorRef.compareAndSet(null, e);
            }
        });
    }

    private void deleteVectorsQuietly(Long knowledgeId) {
        try {
            deleteVectors(knowledgeId);
        } catch (Exception e) {
            log.warn("清理知识向量失败: id={}, {}", knowledgeId, e.getMessage());
        }
    }

    private void fail(Long knowledgeId, String message) {
        String text = message != null ? message : "未知错误";
        update(knowledgeId, 2, 0, text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text);
    }

    private void update(Long knowledgeId, int status, int chunkCount, String errorMessage) {
        UpdateWrapper<KnowledgeBase> wrapper = new UpdateWrapper<>();
        wrapper.eq("id", knowledgeId)
                .set("status", status)
                .set("chunk_count", chunkCount)
                // 用 UpdateWrapper 而不是 updateById：成功时要把上一次的 error_message 显式置空
                .set("error_message", errorMessage)
                .set("updated_at", LocalDateTime.now());
        knowledgeBaseMapper.update(null, wrapper);
    }

    private Map<String, String> loadConfig(String... keys) {
        QueryWrapper<SystemConfig> wrapper = new QueryWrapper<>();
        wrapper.in("config_key", (Object[]) keys);
        Map<String, String> values = new HashMap<>();
        for (SystemConfig config : systemConfigMapper.selectList(wrapper)) {
            values.put(config.getConfigKey(), config.getConfigValue());
        }
        return values;
    }

    private int parseInt(String value, int defaultValue) {
        try {
            return value != null ? Integer.parseInt(value.trim()) : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private double parseDouble(String value, double defaultValue) {
        try {
            return value != null ? Double.parseDouble(value.trim()) : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
