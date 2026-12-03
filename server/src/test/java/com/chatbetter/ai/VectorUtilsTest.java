package com.chatbetter.ai;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VectorUtilsTest {

    @Test
    void formatsVectorAsPgvectorLiteral() {
        String literal = VectorUtils.toPgVector(new float[]{1.0f, -0.5f, 0.25f});
        assertThat(literal).isEqualTo("[1.0,-0.5,0.25]");
    }

    @Test
    void rejectsEmptyVectors() {
        assertThatThrownBy(() -> VectorUtils.toPgVector(new float[0]))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> VectorUtils.toPgVector(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void handlesSingleDimension() {
        assertThat(VectorUtils.toPgVector(new float[]{0.125f})).isEqualTo("[0.125]");
    }
}
