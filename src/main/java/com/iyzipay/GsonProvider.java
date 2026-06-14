package com.iyzipay;

import com.google.gson.*;
import com.google.gson.internal.bind.TypeAdapters;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;

public final class GsonProvider {

    private static final Gson GSON;

    static {
        GsonBuilder builder = new GsonBuilder();

        builder.registerTypeAdapter(BigDecimal.class, new JsonSerializer<BigDecimal>() {
            @Override
            public JsonElement serialize(BigDecimal src, Type typeOfSrc, JsonSerializationContext context) {
                if (src == null) {
                    return JsonNull.INSTANCE;
                }
                return new JsonPrimitive(RequestFormatter.formatPrice(src));
            }
        });

        builder.registerTypeAdapterFactory(new DeterministicOrderTypeAdapterFactory());
        builder.setObjectToNumberStrategy(ToNumberPolicy.LAZILY_PARSED_NUMBER);

        GSON = builder.create();
    }

    private GsonProvider() {
    }

    public static Gson get() {
        return GSON;
    }

    public static String toJson(Object src) {
        return GSON.toJson(src);
    }

    private static final class DeterministicOrderTypeAdapterFactory implements TypeAdapterFactory {

        @Override
        @SuppressWarnings("unchecked")
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            Class<? super T> rawType = type.getRawType();
            if (rawType == null || rawType.isPrimitive()) {
                return null;
            }
            final TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
            return new TypeAdapter<T>() {
                @Override
                public void write(JsonWriter out, T value) throws IOException {
                    if (value == null) {
                        out.nullValue();
                        return;
                    }
                    JsonElement tree = delegate.toJsonTree(value);
                    if (tree.isJsonObject()) {
                        tree = normalizeJsonObject((JsonObject) tree);
                    }
                    TypeAdapters.JSON_ELEMENT.write(out, tree);
                }

                @Override
                public T read(JsonReader in) throws IOException {
                    return delegate.read(in);
                }
            };
        }

        private JsonObject normalizeJsonObject(JsonObject jsonObject) {
            TreeMap<String, JsonElement> sorted = new TreeMap<String, JsonElement>(KEY_COMPARATOR);
            for (Map.Entry<String, JsonElement> entry : jsonObject.entrySet()) {
                JsonElement value = entry.getValue();
                if (shouldSkipEntry(entry.getKey(), value)) {
                    continue;
                }
                if (value.isJsonObject()) {
                    value = normalizeJsonObject(value.getAsJsonObject());
                } else if (value.isJsonArray()) {
                    value = normalizeJsonArray(value.getAsJsonArray());
                }
                sorted.put(entry.getKey(), value);
            }
            JsonObject result = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : sorted.entrySet()) {
                result.add(entry.getKey(), entry.getValue());
            }
            return result;
        }

        private JsonArray normalizeJsonArray(JsonArray jsonArray) {
            JsonArray result = new JsonArray();
            for (JsonElement element : jsonArray) {
                if (element.isJsonObject()) {
                    result.add(normalizeJsonObject(element.getAsJsonObject()));
                } else if (element.isJsonArray()) {
                    result.add(normalizeJsonArray(element.getAsJsonArray()));
                } else {
                    result.add(element);
                }
            }
            return result;
        }

        private boolean shouldSkipEntry(String key, JsonElement value) {
            if (value == null || value.isJsonNull()) {
                return true;
            }
            if (value.isJsonPrimitive()) {
                JsonPrimitive primitive = value.getAsJsonPrimitive();
                if (primitive.isBoolean() && !primitive.getAsBoolean()) {
                    return true;
                }
                if (primitive.isNumber()) {
                    Number num = primitive.getAsNumber();
                    if (num instanceof Byte && num.byteValue() == 0) return true;
                    if (num instanceof Short && num.shortValue() == 0) return true;
                    if (num instanceof Integer && num.intValue() == 0) return true;
                    if (num instanceof Long && num.longValue() == 0L) return true;
                    if (num instanceof Float && num.floatValue() == 0.0f) return true;
                    if (num instanceof Double && num.doubleValue() == 0.0) return true;
                    if (primitive.getAsString().equals("\u0000")) return true;
                }
            }
            return false;
        }

        private static final Comparator<String> KEY_COMPARATOR = new Comparator<String>() {
            @Override
            public int compare(String s1, String s2) {
                return s1.compareTo(s2);
            }
        };
    }
}
