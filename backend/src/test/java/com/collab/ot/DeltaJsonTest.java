package com.collab.ot;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeltaJsonTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void roundTripsQuillDeltaJson() throws Exception {
        Delta delta = Delta.of(
                Op.retain(4),
                Op.insert("Hello", Map.of("bold", true)),
                Op.delete(2),
                Op.retain(1, Map.of("italic", true)));

        String json = mapper.writeValueAsString(delta);
        Delta parsed = mapper.readValue(json, Delta.class);

        assertThat(parsed).isEqualTo(delta);
        assertThat(json).contains("\"retain\":4")
                .contains("\"insert\":\"Hello\"")
                .contains("\"delete\":2");
    }

    @Test
    void parsesDocumentDelta() throws Exception {
        String json = "[{\"insert\":\"Hello \"},{\"insert\":\"world\",\"attributes\":{\"bold\":true}}]";
        Delta delta = mapper.readValue(json, Delta.class);

        assertThat(delta.isDocumentDelta()).isTrue();
        assertThat(delta.targetLength()).isEqualTo(11);
        assertThat(RichTextDocument.fromDelta(delta).toPlainText()).isEqualTo("Hello world");
    }

    @Test
    void serializesNullAttributeValuesForFormattingRemoval() throws Exception {
        Delta delta = Delta.of(Op.retain(3, Map.of("bold", false)));
        String json = mapper.writeValueAsString(delta);
        assertThat(json).isEqualTo("[{\"retain\":3,\"attributes\":{\"bold\":false}}]");

        Delta removal = Delta.of(Op.retain(3, java.util.Collections.singletonMap("bold", null)));
        String removalJson = mapper.writeValueAsString(removal);
        assertThat(removalJson).contains("\"bold\":null");
        assertThat(mapper.readValue(removalJson, Delta.class)).isEqualTo(removal);
    }

    @Test
    void rejectsMalformedDeltas() {
        assertThatThrownBy(() -> mapper.readValue("[{\"retain\":0}]", Delta.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> mapper.readValue("[{\"insert\":\"a\",\"delete\":1}]", Delta.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> mapper.readValue("{\"insert\":\"a\"}", Delta.class))
                .isInstanceOf(Exception.class);
    }

    @Test
    void serializesEmptyDeltaAsEmptyArray() throws Exception {
        assertThat(mapper.writeValueAsString(Delta.empty())).isEqualTo("[]");
        assertThat(mapper.readValue("[]", Delta.class)).isEqualTo(Delta.empty());
    }

    @Test
    void documentDeltaRejectsRetains() {
        assertThatThrownBy(() -> RichTextDocument.fromDelta(
                Delta.of(Op.retain(1), Op.insert("x"))))
                .isInstanceOf(OtValidationException.class);
    }
}
