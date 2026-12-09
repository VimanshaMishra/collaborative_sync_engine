package com.collab.ot;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;

import java.io.IOException;

/** Serializes a {@link Delta} as a Quill Delta JSON array. */
public class DeltaJsonSerializer extends JsonSerializer<Delta> {

    @Override
    public void serialize(Delta delta, JsonGenerator generator, SerializerProvider serializers) throws IOException {
        generator.writeStartArray();
        for (Op op : delta.ops()) {
            generator.writeObject(op);
        }
        generator.writeEndArray();
    }
}
