package com.cyberpet.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * 内存向量存储服务 —— 无需外部数据库的轻量级方案。
 *
 * <p>核心设计：
 * <ul>
 *   <li>向量 + 元数据存于内存中，通过 JSON 文件持久化，重启不丢失</li>
 *   <li>检索使用余弦相似度 + 相关性阈值过滤</li>
 *   <li>初始化异常时自动降级为空记忆继续运行，不影响核心对话功能</li>
 * </ul>
 *
 * <p>配合 {@link EmbeddingService} 完成 RAG 的存储与召回链路。</p>
 */
@Service
public class MemoryVectorStore {

    /** 单条记忆条目 */
    public static class Entry {
        public String id;
        public String text;
        public float[] embedding;
        public long timestamp;

        /** Jackson 反序列化需要无参构造 */
        public Entry() {}

        public Entry(String id, String text, float[] embedding, long timestamp) {
            this.id = id;
            this.text = text;
            this.embedding = embedding;
            this.timestamp = timestamp;
        }
    }

    /** 内存中的向量存储 */
    private final List<Entry> store = new ArrayList<>();

    private final ObjectMapper objectMapper;
    private final Path storeFile;

    /** 初始化是否因 IO 异常降级（不影响主流程） */
    private boolean initError = false;

    public MemoryVectorStore(
            @Value("${rag.store.file:rag-memory.json}") String filePath) {
        this.objectMapper = new ObjectMapper();
        this.storeFile = Paths.get(filePath).toAbsolutePath();
        tryLoad();
    }

    // ==================== 持久化 ====================

    private void tryLoad() {
        try {
            if (Files.exists(storeFile)) {
                String json = Files.readString(storeFile);
                if (!json.isBlank()) {
                    List<Entry> loaded = objectMapper.readValue(json,
                            new TypeReference<List<Entry>>() {});
                    synchronized (store) {
                        store.clear();
                        store.addAll(loaded);
                    }
                }
            }
            System.out.println("[RAG] 向量记忆加载完成，共 " + store.size() + " 条");
        } catch (Exception e) {
            initError = true;
            System.err.println("[RAG] 加载向量记忆失败（将以空记忆运行）: " + e.getMessage());
        }
    }

    private void trySave() {
        if (initError) return;
        try {
            Files.createDirectories(storeFile.getParent());
            String json = objectMapper.writeValueAsString(store);
            Files.writeString(storeFile, json,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (Exception e) {
            System.err.println("[RAG] 保存向量记忆失败: " + e.getMessage());
        }
    }

    // ==================== CRUD ====================

    /**
     * 新增一条记忆。
     *
     * @param text      原文内容
     * @param embedding 对应的向量
     */
    public void add(String text, float[] embedding) {
        if (embedding == null || embedding.length == 0) {
            System.err.println("[RAG] 向量为空，跳过存储");
            return;
        }
        Entry entry = new Entry(UUID.randomUUID().toString(), text, embedding, System.currentTimeMillis());
        synchronized (store) {
            store.add(entry);
        }
        System.out.println("[RAG] 已索引记忆: " + text.substring(0, Math.min(40, text.length())) + "...");
        trySave();
    }

    /**
     * 余弦相似度 Top-K 检索。
     *
     * @param queryEmbedding 查询向量
     * @param topK           最大返回条数
     * @return 匹配的原文列表（按相似度降序排列），低于阈值的不返回
     */
    public List<String> search(float[] queryEmbedding, int topK) {
        if (queryEmbedding == null || queryEmbedding.length == 0) {
            return Collections.emptyList();
        }
        List<Entry> snapshot;
        synchronized (store) {
            if (store.isEmpty()) return Collections.emptyList();
            snapshot = new ArrayList<>(store);
        }
        return snapshot.stream()
                .map(e -> new AbstractMap.SimpleEntry<>(e, cosine(queryEmbedding, e.embedding)))
                .filter(p -> p.getValue() > 0.35)        // 相关性阈值：太低 = 不相关噪音
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .limit(Math.min(topK, 5))                // 最多 5 条，避免 prompt 过长
                .map(p -> p.getKey().text)
                .collect(Collectors.toList());
    }

    /** 计算两个向量的余弦相似度 */
    private double cosine(float[] a, float[] b) {
        if (a.length != b.length) return 0;
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        if (normA == 0 || normB == 0) return 0;
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    // ==================== 辅助 ====================

    public int size() {
        synchronized (store) {
            return store.size();
        }
    }

    public boolean isAvailable() {
        return !initError;
    }

    /**
     * 清空全部记忆（同时删除持久化文件）。
     */
    public void clear() {
        synchronized (store) {
            store.clear();
        }
        trySave();
        System.out.println("[RAG] 向量记忆已清空");
    }
}
