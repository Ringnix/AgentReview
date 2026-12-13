package com.agentreview.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FileHashUtilTest {

    @Test
    @DisplayName("相同内容的哈希一致")
    void shouldProduceSameHashForSameContent() {
        byte[] data = "hello".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThat(FileHashUtil.sha256Hex(data)).isEqualTo(FileHashUtil.sha256Hex(data));
    }

    @Test
    @DisplayName("哈希长度符合 SHA-256 的 64 位十六进制")
    void shouldProduceSha256Length() {
        String hash = FileHashUtil.sha256Hex("hello".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(hash).hasSize(64).matches("^[0-9a-f]{64}$");
    }

    @Test
    @DisplayName("不同内容的哈希不同")
    void shouldProduceDifferentHash() {
        String a = FileHashUtil.sha256Hex("a".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String b = FileHashUtil.sha256Hex("b".getBytes(java.nio.charset.StandardCharsets.UTF_8));

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("行数统计：普通文本")
    void shouldCountLines() {
        assertThat(FileHashUtil.countLines("a\nb\nc")).isEqualTo(3);
    }

    @Test
    @DisplayName("行数统计：末尾换行不额外计行")
    void shouldNotCountTrailingNewline() {
        assertThat(FileHashUtil.countLines("a\nb\n")).isEqualTo(2);
    }

    @Test
    @DisplayName("行数统计：空内容为 0 行")
    void shouldCountZeroForEmpty() {
        assertThat(FileHashUtil.countLines("")).isZero();
        assertThat(FileHashUtil.countLines(null)).isZero();
    }

    @Test
    @DisplayName("行数统计：单行无换行")
    void shouldCountSingleLine() {
        assertThat(FileHashUtil.countLines("only one line")).isEqualTo(1);
    }
}
