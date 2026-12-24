package com.medevidence.service;

/**
 * 文本规范化工具：去掉空白和常见标点、统一全半角，方便做逐字匹配。
 * 保留小数点、正负号、比较符（< >= 等），避免丢失数值语境。
 */
public final class NormalizeUtil {
    private NormalizeUtil() {}

    public static String normalize(String raw) {
        if (raw == null) return "";
        // 全角转半角
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\u3000') sb.append(' '); // 全角空格
            else if (c >= 0xFF01 && c <= 0xFF5E) sb.append((char) (c - 0xFEE0));
            else sb.append(c);
        }
        String s = sb.toString().toLowerCase();
        // 保留中文字符、字母、数字、小数点、正负号、比较符，其他全部去掉；
        // 英文单词之间仍连成一片用于子串匹配。
        return s.replaceAll("[^a-z0-9\u4e00-\u9fa5.+<>%=]+", "");
    }
}