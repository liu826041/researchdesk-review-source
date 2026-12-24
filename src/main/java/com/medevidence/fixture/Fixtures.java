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

    /** 教学文献 C：肿瘤免疫（Immuno-Oncology）。3 页。 */
    public static byte[] makePaperC_TumorImmunology() throws IOException {
        String[][] pages = {
                {
                        "SYNTHETIC TEACHING MATERIAL - Paper C",
                        "Immune Checkpoint Inhibitors in Advanced Solid Tumors",
                        "Synthetic Authors: Wang, Sun, Zhou",
                        "Page 1 of 3",
                        "Background. Programmed cell death 1 (PD-1) blockade has transformed oncology.",
                        "Objective. To assess 3-year overall survival (OS) with anti-PD-1 monotherapy.",
                        "Methods. Multicenter cohort of 284 patients with advanced melanoma, NSCLC or HCC.",
                        "All participants signed written informed consent."
                },
                {
                        "Results. Objective response rate (ORR) was 34.6% (95% CI 29.1-40.5).",
                        "Median OS was 22.3 months in responders vs 5.1 months in non-responders (HR 0.28, p<0.001).",
                        "Grade 3-4 immune-related adverse events occurred in 8.8% of patients.",
                        "No treatment-related deaths were observed.",
                        "A UNIQUE SENTENCE FOR IMMUNO-ONCOLOGY VERIFICATION."
                },
                {
                        "Conclusions. Anti-PD-1 monotherapy achieves durable responses in a subset of advanced solid tumors.",
                        "Limitations. Single-arm, no control arm.",
                        "END OF PAPER C"
                }
        };
        return buildPdf(pages);
    }

    /** 教学文献 D：食管癌（Esophageal Cancer）。3 页。 */
    public static byte[] makePaperD_Esophageal() throws IOException {
        String[][] pages = {
                {
                        "SYNTHETIC TEACHING MATERIAL - Paper D",
                        "Neoadjuvant Chemoradiation for Resectable Esophageal Squamous Cell Carcinoma",
                        "Synthetic Authors: Li, Yang, Wu",
                        "Page 1 of 3",
                        "Introduction. Esophageal cancer has a 5-year survival below 20%.",
                        "Purpose. Evaluate pathologic complete response (pCR) with weekly paclitaxel + carboplatin.",
                        "Methods. Phase II trial enrolling 168 patients with T2-4 N0-1 M0 esophageal SCC."
                },
                {
                        "Results. pCR was achieved in 31.0% (52/168).",
                        "Median disease-free survival (DFS) was 43.2 months in pCR vs 12.8 months in non-pCR (HR 0.35, p=0.002).",
                        "Grade 3 esophagitis occurred in 14.3% of patients.",
                        "Two postoperative deaths were recorded within 30 days.",
                        "A UNIQUE SENTENCE FOR ESOPHAGEAL CANCER VERIFICATION."
                },
                {
                        "Conclusions. Neoadjuvant chemoradiation produces promising pCR and DFS.",
                        "Limitations. Single-institution design.",
                        "END OF PAPER D"
                }
        };
        return buildPdf(pages);
    }

    /** 教学文献 E：乳腺癌（Breast Cancer）。3 页。 */
    public static byte[] makePaperE_Breast() throws IOException {
        String[][] pages = {
                {
                        "SYNTHETIC TEACHING MATERIAL - Paper E",
                        "Adjuvant Pertuzumab in Early HER2-Positive Breast Cancer",
                        "Synthetic Authors: Zhao, Huang, Lin",
                        "Page 1 of 3",
                        "Background. HER2-positive breast cancer accounts for ~15-20% of all breast cancers.",
                        "Objective. Compare invasive disease-free survival (iDFS) with trastuzumab +/- pertuzumab.",
                        "Methods. 488 node-positive or high-risk node-negative HER2-positive breast cancer patients."
                },
                {
                        "Results. 5-year iDFS was 92.3% with dual blockade vs 87.5% with trastuzumab alone (HR 0.56, 95% CI 0.39-0.81, p=0.002).",
                        "Cardiac event rate was 1.8% in the pertuzumab arm vs 1.2% in control (non-significant).",
                        "Grade 3 neutropenia occurred in 22.1% vs 19.6%.",
                        "A UNIQUE SENTENCE FOR BREAST CANCER VERIFICATION."
                },
                {
                        "Conclusions. Adding pertuzumab improves iDFS in early HER2-positive breast cancer.",
                        "Limitations. Mature OS data not yet available.",
                        "END OF PAPER E"
                }
        };
        return buildPdf(pages);
    }

    /** 教学文献 F：肺癌（Lung Cancer, NSCLC）。3 页。 */
    public static byte[] makePaperF_Lung() throws IOException {
        String[][] pages = {
                {
                        "SYNTHETIC TEACHING MATERIAL - Paper F",
                        "EGFR-TKI Osimertinib vs Chemotherapy in EGFR-Mutant Advanced NSCLC",
                        "Synthetic Authors: Chen, Liu, He",
                        "Page 1 of 3",
                        "Introduction. EGFR mutations are present in 15-40% of NSCLC patients.",
                        "Objective. Compare progression-free survival (PFS) of osimertinib vs standard chemotherapy.",
                        "Methods. Randomized phase III trial, 316 treatment-naive patients with EGFR exon 19 deletion or L858R."
                },
                {
                        "Results. Median PFS was 18.9 months with osimertinib vs 10.2 months with chemotherapy (HR 0.46, p<0.001).",
                        "ORR was 77.1% vs 60.8% (p=0.007).",
                        "Grade 3-4 adverse events were less frequent with osimertinib (11.3% vs 23.4%).",
                        "A UNIQUE SENTENCE FOR LUNG CANCER VERIFICATION."
                },
                {
                        "Conclusions. Osimertinib significantly prolongs PFS in EGFR-mutant advanced NSCLC.",
                        "Limitations. Mature OS data still accumulating.",
                        "END OF PAPER F"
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