package dev.onehub.connectors.gmail;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Decides how an attachment can be shown to Claude: as text, as an image Claude
 * can look at, or not at all (with a reason). Pure logic, no Gmail or MCP types.
 */
final class AttachmentReader {
    private AttachmentReader() {}

    static final int MAX_TEXT_CHARS = 50_000;
    /** Claude takes images up to about 5 MB once base64-encoded. */
    static final int MAX_IMAGE_BYTES = 3_750_000;
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/gif", "image/webp");
    private static final Set<String> TEXT_APP_TYPES = Set.of(
            "application/json", "application/xml", "application/javascript", "application/x-yaml", "application/yaml");

    /** A downloaded attachment. */
    record File(String filename, String mimeType, byte[] data) {}

    sealed interface Content permits Text, Image, Unreadable {}

    record Text(String text) implements Content {}

    record Image(String mimeType, byte[] data) implements Content {}

    record Unreadable(String reason) implements Content {}

    static Content read(File f) {
        String type = f.mimeType();
        if (IMAGE_TYPES.contains(type)) {
            return f.data().length <= MAX_IMAGE_BYTES ? new Image(type, f.data())
                    : new Unreadable("the image is " + Attachments.humanSize(f.data().length)
                            + ", larger than the " + Attachments.humanSize(MAX_IMAGE_BYTES) + " Claude can view");
        }
        if (type.startsWith("text/") || TEXT_APP_TYPES.contains(type)) {
            String text = new String(f.data(), StandardCharsets.UTF_8);
            if (type.equals("text/html")) text = MailText.htmlToText(text);
            return new Text(truncate(text));
        }
        return new Unreadable("files of type " + type + " can't be read as text yet");
    }

    static String truncate(String text) {
        return text.length() > MAX_TEXT_CHARS
                ? text.substring(0, MAX_TEXT_CHARS) + "\n\n[... truncated at " + MAX_TEXT_CHARS + " characters ...]"
                : text;
    }
}
