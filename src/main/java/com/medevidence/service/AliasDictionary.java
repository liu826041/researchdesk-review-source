package com.medevidence.service;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 医疗领域常见中英文别名词典。
 * 键为规范化后的主形式（全部小写、去空白与标点），值为同义词集合（含自身）。
 * 检索时：查询词先规范化，再扩展为其所有同义词，最后对每个同义词打分取和。
 */
public final class AliasDictionary {
    private AliasDictionary() {}

    private static final Map<String, Set<String>> CANONICAL_TO_ALIASES = new ConcurrentHashMap<>();
    private static final Map<String, String> ALIAS_TO_CANONICAL = new ConcurrentHashMap<>();

    static {
        register("nsclc", "nsclc", "非小细胞肺癌", "non-small cell lung cancer");
        register("escc", "escc", "食管鳞癌", "食管鳞状细胞癌");
        register("tnbc", "tnbc", "三阴性乳腺癌", "triple-negative breast cancer");
        // 糖化血红蛋白 ↔ HbA1c ↔ glycated hemoglobin
        // canonical 主形式使用正确拼写 hba1c（历史误拼 hb1ac 也纳入同义词以兼容脏数据）
        register("hba1c", "hba1c", "hb a1c", "hb a1 c",
                "hb1ac", "hb 1ac", "hb1 ac",
                "糖化血红蛋白", "糖基化血红蛋白", "血红蛋白a1c",
                "glycated hemoglobin", "glycosylated hemoglobin");

        register("fasting plasma glucose", "fasting plasma glucose", "fpg",
                "空腹血糖", "空腹血浆葡萄糖");

        register("body mass index", "body mass index", "bmi",
                "体重指数", "体质指数");

        register("systolic blood pressure", "systolic blood pressure", "sbp",
                "收缩压", "收缩期血压");

        register("diastolic blood pressure", "diastolic blood pressure", "dbp",
                "舒张压", "舒张期血压");

        register("low density lipoprotein", "low density lipoprotein", "ldl",
                "低密度脂蛋白", "低密度脂蛋白胆固醇", "ldl-c", "ldl cholesterol");

        register("high density lipoprotein", "high density lipoprotein", "hdl",
                "高密度脂蛋白", "高密度脂蛋白胆固醇", "hdl-c", "hdl cholesterol");

        register("triglycerides", "triglycerides", "tg", "甘油三酯");

        register("cholesterol", "cholesterol", "tc", "总胆固醇", "血清总胆固醇");

        register("type 2 diabetes", "type 2 diabetes", "t2dm",
                "2型糖尿病", "二型糖尿病", "type ii diabetes");

        register("type 1 diabetes", "type 1 diabetes", "t1dm",
                "1型糖尿病", "一型糖尿病", "type i diabetes");

        register("hemoglobin", "hemoglobin", "hb", "血红蛋白");

        register("creatinine", "creatinine", "cr", "肌酐", "血清肌酐");

        register("uric acid", "uric acid", "ua", "尿酸", "血清尿酸");

        register("alanine aminotransferase", "alanine aminotransferase", "alt",
                "谷丙转氨酶", "丙氨酸氨基转移酶");

        register("aspartate aminotransferase", "aspartate aminotransferase", "ast",
                "谷草转氨酶", "天冬氨酸氨基转移酶");

        register("glomerular filtration rate", "glomerular filtration rate", "gfr",
                "肾小球滤过率");

        register("estimated glomerular filtration rate", "estimated glomerular filtration rate", "egfr",
                "估算肾小球滤过率", "estimated gfr");

        register("intensive care unit", "intensive care unit", "icu", "重症监护室", "重症监护病房");

        register("hypertension", "hypertension", "高血压");

        register("dyslipidemia", "dyslipidemia", "血脂异常", "高脂血症");

        register("cardiovascular disease", "cardiovascular disease", "cvd",
                "心血管疾病", "心血管病");

        register("coronary artery disease", "coronary artery disease", "cad",
                "冠状动脉疾病", "冠心病");

        register("myocardial infarction", "myocardial infarction", "mi",
                "心肌梗死", "心肌梗塞");

        register("stroke", "stroke", "脑卒中", "中风");

        register("chronic kidney disease", "chronic kidney disease", "ckd",
                "慢性肾脏病", "慢性肾功能不全");

        register("acute kidney injury", "acute kidney injury", "aki",
                "急性肾损伤", "急性肾损害");

        register("hepatocellular carcinoma", "hepatocellular carcinoma", "hcc",
                "肝细胞癌", "原发性肝癌");

        register("non alcoholic fatty liver disease", "non alcoholic fatty liver disease", "nafld",
                "非酒精性脂肪性肝病", "非酒精性脂肪肝");

        register("prediabetes", "prediabetes", "糖尿病前期", "糖代谢异常");

        register("oral glucose tolerance test", "oral glucose tolerance test", "ogtt",
                "口服葡萄糖耐量试验", "糖耐量试验");

        register("weight", "weight", "体重");

        register("waist circumference", "waist circumference", "wc", "腰围");

        register("waist to hip ratio", "waist to hip ratio", "whr", "腰臀比");
    }

    private static void register(String canonical, String... aliases) {
        String c = NormalizeUtil.normalize(canonical);
        Set<String> set = new LinkedHashSet<>();
        set.add(c);
        for (String a : aliases) {
            String norm = NormalizeUtil.normalize(a);
            if (!norm.isEmpty()) set.add(norm);
        }
        CANONICAL_TO_ALIASES.put(c, Collections.unmodifiableSet(set));
        for (String a : set) {
            ALIAS_TO_CANONICAL.putIfAbsent(a, c);
        }
    }

    /** 返回规范化同义词集合（含自身），若未命中则返回仅含自身的单元素集。 */
    public static Set<String> expand(String normalizedTerm) {
        if (normalizedTerm == null || normalizedTerm.isEmpty()) return Set.of();
        String canonical = ALIAS_TO_CANONICAL.get(NormalizeUtil.normalize(normalizedTerm));
        if (canonical == null) return Set.of(normalizedTerm);
        return CANONICAL_TO_ALIASES.getOrDefault(canonical, Set.of(normalizedTerm));
    }
}