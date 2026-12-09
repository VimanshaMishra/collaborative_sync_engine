package com.collab.ot;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;

/** Serializes a single OT operation using the Quill Delta object shape. */
public class OpJsonSerializer extends JsonSerializer<Op> {

    @Override
    public void serialize(Op op, JsonGenerator generator, SerializerProvider serializers) throws IOException {
        generator.writeStartObject();
        switch (op.type()) {
            case INSERT -> generator.writeStringField("insert", op.text());
            case RETAIN -> generator.writeNumberField("retain", op.length());
            case DELETE -> generator.writeNumberField("delete", op.length());
        }
        if (op.hasAttributes()) {
            generator.writeObjectField("attributes", op.attributes());
        }
        generator.writeEndObject();
    }
}
