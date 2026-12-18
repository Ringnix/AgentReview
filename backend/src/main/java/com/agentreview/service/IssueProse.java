package com.agentreview.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Chinese rendering for English null-pointer findings stored by the review agents. */
final class IssueProse {
    private static final Pattern NULL_DESCRIPTION = Pattern.compile(
            "The method '([^']+)' may throw a NullPointerException if '([^']+)' is null or if the '([^']+)' "
                    + "passed to it is invalid, leading to a system crash\\.");
    private static final Pattern NULL_SUGGESTION = Pattern.compile(
            "Add null checks for '([^']+)' and handle the case where '([^']+)' returns null\\.");

    private IssueProse() {}

    static String description(String text) {
        if (text == null) return null;
        return NULL_DESCRIPTION.matcher(text).replaceAll(match ->
                Matcher.quoteReplacement("若 " + match.group(2) + " 为 null，或传入的 "
                        + match.group(3) + " 无效，调用 " + match.group(1)
                        + " 可能抛出空指针异常（NullPointerException），导致系统崩溃。"));
    }

    static String suggestion(String text) {
        if (text == null) return null;
        return NULL_SUGGESTION.matcher(text).replaceAll(match ->
                java.util.regex.Matcher.quoteReplacement("调用前检查 " + match.group(1) + " 是否为 null，并处理 "
                        + match.group(2) + " 返回 null 的情况。"));
    }
}
