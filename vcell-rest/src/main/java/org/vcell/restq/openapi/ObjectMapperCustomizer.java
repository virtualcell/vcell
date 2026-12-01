package org.vcell.restq.openapi;

import cbit.vcell.parser.Expression;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import jakarta.ws.rs.ext.Provider;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.document.KeyValue;

import java.io.IOException;

@Provider
public class ObjectMapperCustomizer implements io.quarkus.jackson.ObjectMapperCustomizer {

    @Override
    public void customize(ObjectMapper objectMapper) {
        // the shared wire settings (Quarkus's defaults already; applied so that sched's event payloads, written with
        // WireJson.MAPPER, and this mapper cannot drift apart: docs/sched-event-log-proposal.md §3.4)
        WireJson.configure(objectMapper);
        SimpleModule myModule = new SimpleModule();
        myModule.addSerializer(KeyValue.class, new KeyValueSerializer());
        myModule.addSerializer(Expression.class, new ExpressionSerializer());
        objectMapper.registerModule(myModule);
    }

    private static class KeyValueSerializer extends StdSerializer<KeyValue> {

        public KeyValueSerializer() {
            super(KeyValue.class);
        }

        @Override
        public void serialize(KeyValue kv, JsonGenerator jsonGenerator, SerializerProvider serializerProvider) throws IOException {
            jsonGenerator.writeString(kv.toString());
        }
    }

    private static class ExpressionSerializer extends StdSerializer<Expression> {

        public ExpressionSerializer() {
            super(Expression.class);
        }

        @Override
        public void serialize(Expression ex, JsonGenerator jsonGenerator, SerializerProvider serializerProvider) throws IOException {
            jsonGenerator.writeString(ex.infix());
        }
    }
}
