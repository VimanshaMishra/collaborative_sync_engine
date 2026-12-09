package com.collab.ot;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.ObjectCodec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.DeserializationContext;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Deserializes the Quill Delta object shape into an {@link Op}. */
public class OpJsonDeserializer extends JsonDeserializer<Op> {

    @Override
    public Op deserialize(JsonParser parser, DeserializationContext context) throws IOException {
        JsonNode node = parser.getCodec().readTree(parser);
        return parse(node, parser.getCodec());
    }

    static Op parse(JsonNode node, ObjectCodec codec) {
        if (node == null || !node.isObject()) {
            throw new OtValidationException("Each delta operation must be a JSON object");
        }
        int kinds = 0;
        Op result = null;

        JsonNode insert = node.get("insert");
        if (insert != null) {
            kinds++;
            if (!insert.isTextual()) {
                throw new OtValidationException("Delta 'insert' must be a string");
            }
            result = Op.insert(insert.asText(), attributes(node, codec));
        }
        JsonNode retain = node.get("retain");
        if (retain != null) {
            kinds++;
            if (!retain.isIntegralNumber() || retain.asInt() <= 0) {
                throw new OtValidationException("Delta 'retain' must be a positive integer");
            }
            result = Op.retain(retain.asInt(), attributes(node, codec));
        }
        JsonNode delete = node.get("delete");
        if (delete != null) {
            kinds++;
            if (!delete.isIntegralNumber() || delete.asInt() <= 0) {
                throw new OtValidationException("Delta 'delete' must be a positive integer");
            }
            result = Op.delete(delete.asInt());
        }
        if (kinds != 1) {
            throw new OtValidationException("Delta operation must contain exactly one of insert/retain/delete");
        }
        return result;
    }

    private static Map<String, Object> attributes(JsonNode node, ObjectCodec codec) {
        JsonNode attributes = node.get("attributes");
        if (attributes == null || attributes.isNull()) {
            return null;
        }
        if (!attributes.isObject()) {
            throw new OtValidationException("Delta 'attributes' must be an object");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        attributes.fields().forEachRemaining(entry -> {
            try {
                result.put(entry.getKey(), codec.treeToValue(entry.getValue(), Object.class));
            } catch (IOException exception) {
                throw new OtValidationException("Invalid attribute value for " + entry.getKey(), exception);
            }
        });
        return result;
    }
}
