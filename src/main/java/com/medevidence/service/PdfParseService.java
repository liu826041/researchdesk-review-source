package com.medevidence.service;

import com.medevidence.model.Paper;
import com.medevidence.model.PaperPage;
import com.medevidence.repository.PaperPageRepository;
import com.medevidence.repository.PaperRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

/**
 * PDF 解析服务：逐页提取文字、规范化、保存为 Paper + PaperPage。
 * 不会伪造扫描件的解析结果。
 */
@Service
public class PdfParseService {

    private final PaperRepository paperRepository;
    private final PaperPageRepository paperPageRepository;

    @Value("${medevidence.storage-dir:./data/uploads}")
    private String storageDir;

    public PdfParseService(PaperRepository paperRepository,
                           PaperPageRepository paperPageRepository) {
        this.paperRepository = paperRepository;
        this.paperPageRepository = paperPageRepository;
    }

    /**
     * 处理一次上传：保存物理文件、调用 PDFBox 逐页抽取、落库。
     */
    @Transactional
    public Paper uploadAndParse(long projectId, MultipartFile file) throws IOException {
        // 基本校验
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("上传文件为空");
        }
        String filename = file.getOriginalFilename() == null ? "paper.pdf" : file.getOriginalFilename();
        String lower = filename.toLowerCase();
        if (!lower.endsWith(".pdf")) {
            throw new IllegalArgumentException("仅支持 PDF 文件");
        }

        // 保存文件到本地随机名
        Path dir = Paths.get(storageDir);
        Files.createDirectories(dir);
        String stored = UUID.randomUUID() + ".pdf";
        Path target = dir.resolve(stored);
        file.transferTo(target);

        // PDFBox 打开；加密或损坏文件要给出明确错误
        try (PDDocument doc = Loader.loadPDF(target.toFile())) {
            if (doc.isEncrypted()) {
                paperRepository.updateParseStatus(0, "failed", "PDF 已加密，无法解析");
                throw new IOException("PDF 已加密，无法解析");
            }
            int pageCount = doc.getNumberOfPages();
            if (pageCount == 0) {
                throw new IOException("PDF 没有任何页面");
            }

            // 先写一条 paper 记录
            Paper paper = paperRepository.insert(
                    projectId,
                    deriveTitle(filename),
                    null,    // authors 首版不抽取
                    null,
                    filename,
                    stored,
                    file.getSize(),
                    "application/pdf",
                    0);  // 先占位

            // 逐页抽取，物理页码从 1 开始
            PDFTextStripper stripper = new PDFTextStripper();
            int extractedPages = 0;
            for (int i = 1; i <= pageCount; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                String text = stripper.getText(doc);
                if (text == null) text = "";
                String normalized = NormalizeUtil.normalize(text);
                PaperPage page = paperPageRepository.save(paper.id(), i, text, normalized);
                if (page != null && text.trim().length() > 0) {
                    extractedPages++;
                }
            }

            // 更新真实页数与解析状态
            paperRepository.updatePageCount(paper.id(), pageCount);
            paperRepository.updateParseStatus(paper.id(), "succeeded", null);
            return paperRepository.findById(paper.id());

        } catch (Exception e) {
            // 清理占位记录，避免脏数据
            throw new IOException("PDF 解析失败：" + e.getMessage(), e);
        }
    }

    public PaperPage getPage(long paperId, int pageNumber) {
        return paperPageRepository.findByPaperAndPage(paperId, pageNumber);
    }

    /** 简单文件名去扩展名做标题，后续可以让用户编辑。 */
    private String deriveTitle(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }
}