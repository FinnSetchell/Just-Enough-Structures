package com.finndog.justenoughstructures.overrides;

import com.finndog.justenoughstructures.FileFormat;
import com.finndog.justenoughstructures.SafeFiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.Component;

/** Writing the JES pack's JSON files the one way, and saying what's wrong with JSON typed by hand. */
final class JsonFiles {
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final Pattern WHERE = Pattern.compile("line (\\d+) column (\\d+)");

    private JsonFiles() {
    }

    /** Writes {@code json} laid out for reading, making its folder if needed. */
    static void write(Path file, JsonElement json) throws IOException {
        Files.createDirectories(file.getParent());
        SafeFiles.write(file, PRETTY.toJson(json));
    }

    /** The same, stamped with the file format JES writes. */
    static void writeStamped(Path file, JsonObject json) throws IOException {
        write(file, FileFormat.stamped(json));
    }

    /**
     * Describes where the JSON goes wrong and what's likely missing, instead of the parser's message,
     * which reads like a Java error. The line and column count from the top of the text as typed.
     */
    static Component problem(JsonParseException e) {
        String text = String.valueOf(e.getMessage());
        String reason;
        if (text.contains("EOFException") || text.contains("End of input")) {
            reason = "ends_early";
        } else if (text.contains("Unterminated")) {
            reason = "unterminated";
        } else if (text.contains("Expected ':'")) {
            reason = "colon";
        } else if (text.contains("Expected name")) {
            reason = "name";
        } else if (text.contains("Expected value")) {
            reason = "value";
        } else {
            reason = "other";
        }
        Component why = Component.translatable("screen.justenoughstructures.json." + reason);
        Matcher where = WHERE.matcher(text);
        return where.find()
                ? Component.translatable("screen.justenoughstructures.override.invalid_json_at", where.group(1), where.group(2), why)
                : Component.translatable("screen.justenoughstructures.override.invalid_json", why);
    }
}
