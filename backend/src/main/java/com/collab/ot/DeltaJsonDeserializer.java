package com.collab.ot;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.DeserializationContext;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Deserializes a Quill Delta JSON array into a {@link Delta}. */
public class DeltaJsonDeserializer extends JsonDeserializer<Delta> {

    @Override
    public Delta deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode node = parser.getCodec().readTree(parser);
        if (node == null || !node.isArray()) {
            throw new OtValidationException("A delta must be a JSON array");
        }
        List<Op> ops = new ArrayList<>();
        for (JsonNode opNode : node) {
            ops.add(OpJsonDeserializer.parse(opNode, parser.getCodec()));
        }
        return Delta.of(ops);
    }
}
