package openthedoor.lab;

import static openthedoor.lab.Protocol.*;
import static openthedoor.lab.WireTypes.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Closed schema. Only types declared by our records participate in parsing. */
public final class ProfileJson {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting()
            .setStrictness(Strictness.STRICT).disableHtmlEscaping().create();
    private static final Pattern NAME = Pattern.compile("[\\p{L}_][\\p{L}\\p{M}\\p{N}_]*");
    private static final Pattern INT = Pattern.compile("-?(?:0|[1-9][0-9]*)");
    private static final Map<Class<?>, Map<String, Type>> SCHEMA = schema();

    // Immutable records allow a cheap identity check in the inner decoding loop.
    private static final ThreadLocal<WeakReference<Profile>> LAST = new ThreadLocal<>();
    private ProfileJson() {}

    public static Profile parse(String json) {
        require(json != null && json.length() <= LIMIT
                && json.getBytes(StandardCharsets.UTF_8).length <= LIMIT, "JSON_SIZE");
        try (JsonReader in = new JsonReader(new StringReader(json))) {
            in.setStrictness(Strictness.STRICT);
            check(in, Profile.class, 0);
            require(in.peek() == JsonToken.END_DOCUMENT, "JSON_TRAILING");
        } catch (IOException | IllegalStateException ex) {
            throw new IllegalArgumentException("JSON");
        }
        Profile profile;
        try {
            profile = JSON.fromJson(json, Profile.class);
        } catch (RuntimeException ex) {
            throw new IllegalArgumentException("JSON");
        }
        validate(profile);
        return profile;
    }

    /** For rendering a trusted GUI draft only. Persist or export exclusively via write(). */
    public static String draft(Profile profile) { return JSON.toJson(profile); }

    public static String write(Profile profile) {
        validate(profile);
        return draft(profile);
    }

    private static Map<Class<?>, Map<String, Type>> schema() {
        Map<Class<?>, Map<String, Type>> schema = new HashMap<>();
        for (Class<?> type : List.of(Profile.class, Message.class, Field.class, Framing.class, Step.class)) {
            Map<String, Type> members = new HashMap<>();
            for (RecordComponent c : type.getRecordComponents()) members.put(c.getName(), c.getGenericType());
            schema.put(type, Map.copyOf(members));
        }
        return Map.copyOf(schema);
    }

    // Gson record conversion alone can accept duplicates, missing keys and scalar coercion.
    private static void check(JsonReader in, Type type, int depth) throws IOException {
        require(depth <= 24, "DEPTH");
        JsonToken token = in.peek();
        if (type == String.class) {
            require(token == JsonToken.STRING, "JSON_STRING");
            text(in.nextString(), 8192);
        } else if (type == int.class) {
            require(token == JsonToken.NUMBER, "JSON_INT");
            String literal = in.nextString();
            require(literal.length() <= 11 && INT.matcher(literal).matches(), "JSON_INT");
            try { Integer.parseInt(literal); }
            catch (NumberFormatException ex) { throw new IllegalArgumentException("JSON_INT"); }
        } else if (type == boolean.class) {
            require(token == JsonToken.BOOLEAN, "JSON_BOOLEAN");
            in.nextBoolean();
        } else if (type instanceof ParameterizedType list && list.getRawType() == List.class) {
            require(token == JsonToken.BEGIN_ARRAY, "JSON_ARRAY");
            in.beginArray();
            int size = 0;
            while (in.hasNext()) {
                require(++size <= 512, "ARRAY");
                check(in, list.getActualTypeArguments()[0], depth + 1);
            }
            in.endArray();
        } else {
            require(token == JsonToken.BEGIN_OBJECT, "JSON_OBJECT");
            in.beginObject();
            boolean labels = type instanceof ParameterizedType map && map.getRawType() == Map.class;
            Map<String, Type> members = labels ? Map.of() : SCHEMA.get(type);
            Set<String> seen = new HashSet<>();
            while (in.hasNext()) {
                String name = in.nextName();
                require(name.length() <= 64 && seen.add(name) && seen.size() <= 256, "JSON_KEY");
                Type expected = labels ? String.class : members.get(name);
                require(expected != null, "JSON_UNKNOWN");
                check(in, expected, depth + 1);
            }
            require(labels || seen.size() == members.size(), "JSON_MISSING");
            in.endObject();
        }
    }

    public static void validate(Profile profile) {
        require(profile != null, "PROFILE");
        var cached = LAST.get();
        if (cached != null && cached.get() == profile) return;
        try {
            require(FORMAT.equals(profile.format()), "FORMAT");
            try {
                require(profile.id().length() == 36 && UUID.fromString(profile.id()).toString().equals(profile.id()), "UUID");
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("UUID");
            }
            require(profile.version() > 0, "VERSION");
            title(profile.name());
            text(profile.description(), 8192);
            text(profile.author(), 128);
            title(profile.transport());
            text(profile.framing().kind(), 32);
            text(profile.framing().order(), 2);
            text(profile.framing().delimiter(), 256);
            LabFraming.validate(profile.framing());
            require(profile.pipeline().size() <= 8, "PIPELINE");
            for (Step step : profile.pipeline()) {
                text(step.kind(), 32);
                text(step.parameter(), 8192);
            }
            LabPipeline.validate(profile.pipeline());
            require(!profile.messages().isEmpty() && profile.messages().size() <= 64, "MESSAGES");
            Set<String> names = new HashSet<>();
            Budget budget = new Budget();
            for (Message message : profile.messages()) {
                title(message.name());
                require(names.add(message.name()), "DUPLICATE_MESSAGE");
                text(message.id(), 128);
                require(Set.of("A", "B", "BOTH").contains(message.direction()), "DIRECTION");
                fields(message.fields(), 1, budget);
            }
            require(draft(profile).getBytes(StandardCharsets.UTF_8).length <= LIMIT, "JSON_SIZE");
        } catch (NullPointerException ex) {
            throw new IllegalArgumentException("MISSING");
        }
        LAST.set(new WeakReference<>(profile));
    }

    private static void title(String value) {
        text(value, 128);
        require(!value.isBlank() && value.chars().noneMatch(Character::isISOControl), "NAME");
    }

    private static void text(String s, int max) {
        require(s.length() <= max, "SIZE");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isSurrogate(c))
                require(Character.isHighSurrogate(c) && ++i < s.length()
                        && Character.isLowSurrogate(s.charAt(i)), "UNICODE");
        }
    }

    private static final class Budget {
        int fields;
        int labels;
        int characters;
    }

    private static int fields(List<Field> fields, int depth, Budget budget) {
        require(depth <= 8, "DEPTH");
        require(!fields.isEmpty() && fields.size() <= 512, "FIELDS");
        int minimum = 0;
        Map<String, Field> prior = new HashMap<>();
        for (Field f : fields) {
            require(++budget.fields <= 512, "FIELDS");
            text(f.name(), 64);
            require(NAME.matcher(f.name()).matches(), "FIELD_NAME");
            try {
                require(!prior.containsKey(f.name()), "DUPLICATE_FIELD");
                text(f.type(), 16);
                text(f.description(), 8192);
                text(f.constant(), 8192);
                text(f.min(), 64);
                text(f.max(), 64);
                text(f.condition(), 256);
                text(f.lengthFrom(), 64);
                text(f.countFrom(), 64);
                text(f.delimiter(), 64);
                budget.characters += f.description().length() + f.constant().length();
                require(budget.characters <= LIMIT / 2, "JSON_SIZE");
                require(f.offset() >= -1 && f.offset() <= LIMIT && f.size() >= -1 && f.size() <= LIMIT, "SIZE");
                require(Set.of("BE", "LE").contains(f.order()), "ORDER");
                require(f.count() >= 1 && f.count() <= MAX_ELEMENTS, "COUNT");
                if (!f.countFrom().isEmpty()) {
                    require(f.count() == 1, "COUNT");
                    require(integer(reference(prior, f.countFrom())), "REFERENCE");
                }
                if (!f.lengthFrom().isEmpty()) require(integer(reference(prior, f.lengthFrom())), "REFERENCE");
                if (!f.condition().isEmpty()) {
                    int eq = f.condition().indexOf('=');
                    require(eq > 0, "CONDITION");
                    Field source = reference(prior, f.condition().substring(0, eq));
                    String expected = f.condition().substring(eq + 1);
                    require(canonical(source, expected).equals(expected), "CONDITION");
                    constrain(source, expected);
                }
                validateType(f, budget);
                // A proven overlap or a mandatory span outside the input cap cannot ever decode.
                // Conditional and dynamically repeated fields can be absent, so check them at runtime.
                int span = switch (f.type()) {
                    case "STRUCT" -> fields(f.children(), depth + 1, budget);
                    case "VARINT" -> 1;
                    default -> width(f) > 0 ? width(f) : Math.max(0, f.size()) + f.prefix() + f.delimiter().length() / 2;
                };
                if (f.condition().isEmpty() && f.countFrom().isEmpty()) {
                    if (f.offset() != -1) {
                        require(f.offset() >= minimum, "OVERLAP");
                        minimum = f.offset();
                    }
                    require((long) minimum + (long) span * f.count() <= LIMIT, "SIZE");
                    minimum += span * f.count();
                }
                prior.put(f.name(), f);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException(f.name() + " " + ex.getMessage());
            }
        }
        return minimum;
    }

    private static Field reference(Map<String, Field> prior, String name) {
        Field source = prior.get(name);
        require(source != null && source.condition().isEmpty() && source.count() == 1
                && source.countFrom().isEmpty() && !source.type().equals("STRUCT"), "REFERENCE");
        return source;
    }

    private static void validateType(Field f, Budget budget) {
        int width = width(f);
        boolean struct = f.type().equals("STRUCT");
        require(struct == !f.children().isEmpty(), "CHILDREN");
        require(f.prefix() == 0 || f.prefix() == 1 || f.prefix() == 2 || f.prefix() == 4, "PREFIX");
        int lengths = (f.prefix() > 0 ? 1 : 0) + (f.delimiter().isEmpty() ? 0 : 1)
                + (f.lengthFrom().isEmpty() ? 0 : 1);
        if (width < 0) {
            require(lengths + (f.size() >= 0 ? 1 : 0) <= 1, "LENGTH");
            require(f.size() < 0 || f.size() % alignment(f) == 0, "LENGTH");
            if (!f.delimiter().isEmpty()) require(hex(f.delimiter()).length % alignment(f) == 0, "DELIMITER");
        } else {
            require(lengths == 0 && (f.size() == -1 || (width > 0 && f.size() == width)), "WIDTH");
        }
        boolean labels = f.type().equals("ENUM") || f.type().equals("FLAGS");
        require(labels == !f.labels().isEmpty() && f.labels().size() <= 256, "LABELS");
        if (labels) {
            require(width == 1 || width == 2 || width == 4 || width == 8, "WIDTH");
            for (var entry : f.labels().entrySet()) {
                require(++budget.labels <= 4096, "LABELS");
                title(entry.getValue());
                require(canonical(f, entry.getKey()).equals(entry.getKey()), "LABELS");
                if (f.type().equals("FLAGS")) require(Long.bitCount(number(f, entry.getKey())) == 1, "FLAGS");
            }
        }
        if (!f.min().isEmpty() || !f.max().isEmpty()) {
            require(integer(f) || f.type().startsWith("FLOAT") || labels, "RANGE");
            if (!f.min().isEmpty()) canonical(f, f.min());
            if (!f.max().isEmpty()) canonical(f, f.max());
            if (!f.min().isEmpty() && !f.max().isEmpty()) require(compare(f, f.min(), f.max()) <= 0, "RANGE");
        }
        if (!f.constant().isEmpty()) {
            require(!struct, "CONSTANT");
            constrain(f, canonical(f, f.constant()));
            if (width < 0) {
                byte[] value = content(f, f.constant());
                require(f.size() == -1 || f.size() == value.length, "LENGTH");
                require(f.prefix() != 1 || value.length <= 255, "PREFIX");
            }
        }
    }
}
