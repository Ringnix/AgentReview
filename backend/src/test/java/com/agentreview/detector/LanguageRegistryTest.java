package com.agentreview.detector;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class LanguageRegistryTest {
    @ParameterizedTest
    @CsvSource({"java,java", "kt,kotlin", "py,python", "js,javascript", "mts,typescript", "jsx,jsx",
            "tsx,tsx", "vue,vue", "go,go", "rs,rust", "h,c", "hpp,cpp", "cs,csharp", "php,php",
            "rb,ruby", "swift,swift", "sql,sql", "sh,bash"})
    void recognizesRegisteredLanguages(String extension, String language) {
        var file = LanguageRegistry.classify("src/example." + extension, "example", false);
        assertThat(file.language()).isEqualTo(language);
        assertThat(file.reviewable()).isTrue();
    }

    @Test
    void classifiesContentAndProjectRoles() {
        assertThat(LanguageRegistry.classify("tools/run", "#!/usr/bin/env python3\nprint(1)", false).language())
                .isEqualTo("python");
        assertThat(LanguageRegistry.classify("tests/test_file.py", "pass", false).kind())
                .isEqualTo(LanguageRegistry.Kind.TEST);
        assertThat(LanguageRegistry.classify("package.json", "{}", false).contextOnly()).isTrue();
        assertThat(LanguageRegistry.classify("example.xyz", "unknown", false).confidence()).isZero();
        assertThat(LanguageRegistry.classify("dist/example.js", "example", false).reviewable()).isFalse();
        assertThat(LanguageRegistry.classify(".env.production", "CONFIG=value", false).contextOnly()).isFalse();
        assertThat(LanguageRegistry.classify("binary.py", "print(\0)", false).kind()).isEqualTo(LanguageRegistry.Kind.BINARY);
    }
}
