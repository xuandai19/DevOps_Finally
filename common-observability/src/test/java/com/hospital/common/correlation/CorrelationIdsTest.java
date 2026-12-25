package com.hospital.common.correlation;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CorrelationIdsTest {

    @Test
    void keepsValidIncomingId() {
        assertThat(CorrelationIds.resolve("demo-123.abc_XYZ")).isEqualTo("demo-123.abc_XYZ");
    }

    @Test
    void trimsWhitespaceAroundValidId() {
        assertThat(CorrelationIds.resolve("  abc-1  ")).isEqualTo("abc-1");
    }

    @Test
    void generatesNewIdWhenMissing() {
        assertThat(CorrelationIds.resolve(null)).hasSize(36);
        assertThat(CorrelationIds.resolve("   ")).hasSize(36);
    }

    @Test
    void rejectsUnsafeValuesToPreventLogInjection() {
        String generated = CorrelationIds.resolve("abc\nINJECTED {\"level\":\"ERROR\"}");
        assertThat(generated).doesNotContain("INJECTED").hasSize(36);
        assertThat(CorrelationIds.resolve("x".repeat(65))).hasSize(36);
    }
}
