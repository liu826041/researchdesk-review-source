package com.medevidence.agent;

/**
 * 问题解析 Agent：把用户自然语言问题拆成可检索关键词。
 * 无模型时退化为直接返回原问题。
 */
public interface QueryAgent {
    /** 返回用于检索的关键词列表（空格拼接亦可）；永远非 null。 */
    String extractKeywords(String question);

    /** Agent 名称，用于轨迹记录。 */
    default String name() { return "QueryAgent"; }
}