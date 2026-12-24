package com.medevidence.agent;

/** 单个 Agent 的执行结果，供轨迹展示。 */
public record AgentResult(
        boolean success,
        String output,
        String error
) {
    public static AgentResult ok(String output) { return new AgentResult(true, output, null); }
    public static AgentResult fail(String error) { return new AgentResult(false, null, error); }
}