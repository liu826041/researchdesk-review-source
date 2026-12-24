package com.medevidence.fixture;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 合成教学 PDF 生成器。所有文本均为自编示例，不代表真实论文。
 * 生成的文件名都会包含 "SYNTHETIC" 以免被误认为真实文献。
 */
public final class Fixtures {
    private Fixtures() {}

    /**
     * 论文 A：3 页，内容包含 "ACEI"、"血压"、"合并症" 等关键词。
     * 在第 2 页有一段非常独特的引文，便于测试逐字核验。
     */
    public static byte[] makePaperA() throws IOException {
        String[][] pages = {
                { // page 1
                        "SYNTHETIC TEACHING MATERIAL - Paper A",
                        "A Randomized Controlled Study of ACEI Agents",
                        "Synthetic Authors: Zhang, Li, Wang",
                        "Page 1 of 3",
                        "Background. Hypertension is a major risk factor for cardiovascular events.",
                        "ACE inhibitors (ACEI) have been widely used as first-line therapy in recent years.",
                        "Methods. We enrolled 240 adult patients with essential hypertension.",
                        "All participants provided written informed consent."
                },
                { // page 2
                        "Results. After 12 weeks of treatment, the ACEI group showed",
                        "a mean reduction of systolic blood pressure by 14.6 mmHg.",
                        "The most common adverse event was dry cough, reported by 12.5% of patients.",
                        "A UNIQUE SENTENCE FOR VERIFICATION TESTING.",
                        "(This sentence appears only on page 2 of paper A.)",
                        "Conclusions. ACEI demonstrated good efficacy and tolerability in this cohort."
                },
                { // page 3
                        "Limitations. Single-center study, limited generalizability.",
                        "Funding. Synthetic teaching grant.",
                        "References. None — this is not a real paper.",
                        "END OF PAPER A"
                }
        };
        return buildPdf(pages);
    }

    /**
     * 论文 B：3 页，糖尿病主题，内容完全不同。
     * 用来测试"引文来自另一篇论文"。
     */
    public static byte[] makePaperB() throws IOException {
        String[][] pages = {
                { // page 1
                        "SYNTHETIC TEACHING MATERIAL - Paper B",
                        "Metformin and Glycemic Control in Type 2 Diabetes",
                        "Synthetic Authors: Chen, Zhao, Liu",
                        "Page 1 of 3",
                        "Introduction. Type 2 diabetes prevalence is rising globally.",
                        "Metformin remains the first-line oral glucose-lowering agent."
                },
                { // page 2
                        "Methods. 312 participants with newly diagnosed type 2 diabetes.",
                        "Primary outcome: change in HbA1c at 24 weeks.",
                        "Results. HbA1c decreased from 8.2% to 6.9% on average.",
                        "A DIFFERENT UNIQUE SENTENCE ONLY IN PAPER B PAGE 2."
                },
                { // page 3
                        "Conclusions. Metformin effectively lowers HbA1c in this synthetic cohort.",
                        "Adverse events were mostly gastrointestinal and mild.",
                        "END OF PAPER B"
                }
        };
        return buildPdf(pages);
    }

    public static Path writeToTemp(byte[] pdf, String filename) throws IOException {
        Path p = Files.createTempFile("medevidence-" + filename + "-", ".pdf");
        Files.write(p, pdf);
        return p;
    }

    /**
     * 使用 PDFBox 合成一份 PDF。每页写多行文本，使用内置 Helvetica。
     */
    private static byte[] buildPdf(String[][] pageLines) throws IOException {
        try (PDDocument doc = new PDDocument();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            for (String[] lines : pageLines) {
                PDPage page = new PDPage();
                doc.addPage(page);
                PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 11);
                    // 从顶部往下写
                    float y = 750;
                    cs.newLineAtOffset(50, y);
                    for (String line : lines) {
                        cs.showText(line);
                        cs.newLineAtOffset(0, -18);
                        y -= 18;
                    }
                    cs.endText();
                }
            }
            doc.save(baos);
            return baos.toByteArray();
        }
    }
}