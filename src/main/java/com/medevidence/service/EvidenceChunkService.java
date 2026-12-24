package com.medevidence.service;

import com.medevidence.model.EvidenceChunk;
import com.medevidence.model.PaperPage;
import com.medevidence.repository.EvidenceChunkRepository;
import com.medevidence.repository.PaperPageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 将每页原文切成 EvidenceChunk。首版按段落（空行分隔）切片；
 * 过长段落再按窗口截断，保证检索粒度。
 */
@Service
public class EvidenceChunkService {

    private final PaperPageRepository pageRepository;
    private final EvidenceChunkRepository chunkRepository;

    private static final int MAX_CHARS_PER_CHUNK = 600;
    private static final int OVERLAP_CHARS = 80;

    public EvidenceChunkService(PaperPageRepository pageRepository,
                                EvidenceChunkRepository chunkRepository) {
        this.pageRepository = pageRepository;
        this.chunkRepository = chunkRepository;
    }

    @Transactional
    public List<EvidenceChunk> chunkPaper(long paperId) {
        List<PaperPage> pages = pageRepository.findByPaperId(paperId);
        List<EvidenceChunk> all = new ArrayList<>();
        for (PaperPage page : pages) {
            all.addAll(chunkPage(page));
        }
        return all;
    }

    private List<EvidenceChunk> chunkPage(PaperPage page) {
        List<EvidenceChunk> out = new ArrayList<>();
        String text = page.text() == null ? "" : page.text();
        String normalized = page.normalizedText() == null ? "" : page.normalizedText();
        // 原始分段：空行切
        String[] paragraphs = text.split("\n\\s*\n");
        int cursor = 0;
        for (String para : paragraphs) {
            String p = para.trim();
            if (p.isEmpty()) continue;
            String pNorm = NormalizeUtil.normalize(p);
            if (p.length() <= MAX_CHARS_PER_CHUNK) {
                EvidenceChunk chunk = chunkRepository.insert(
                        page.paperId(), page.pageNumber(), null,
                        p, pNorm, cursor, cursor + p.length());
                out.add(chunk);
                cursor += p.length();
            } else {
                // 长段落滑窗切
                int start = 0;
                while (start < p.length()) {
                    int end = Math.min(p.length(), start + MAX_CHARS_PER_CHUNK);
                    String piece = p.substring(start, end);
                    String pieceNorm = NormalizeUtil.normalize(piece);
                    EvidenceChunk chunk = chunkRepository.insert(
                            page.paperId(), page.pageNumber(), null,
                            piece, pieceNorm,
                            cursor + start, cursor + end);
                    out.add(chunk);
                    if (end >= p.length()) break;
                    start = end - OVERLAP_CHARS;
                }
                cursor += p.length();
            }
        }
        return out;
    }

    /** 面向项目的简易词项检索。 */
    public List<EvidenceChunk> searchInProject(long projectId, String keyword) {
        return chunkRepository.search(projectId, keyword);
    }
}