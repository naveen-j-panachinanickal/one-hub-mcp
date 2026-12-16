package dev.onehub.connectors.gmail;

import com.google.api.services.gmail.model.MessagePart;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Finds attachments inside a Gmail message.
 *
 * <p>Attachments are named by their MIME part id (e.g. "1", "1.2"), which stays the
 * same every time the message is fetched. Gmail's own attachmentId changes on each
 * fetch, so it is never shown to Claude.
 */
final class Attachments {
    private Attachments() {}

    record Info(String partId, String filename, String mimeType, long size) {
        String describe() {
            return "%s (part %s, %s, %s)".formatted(filename, partId, mimeType, humanSize(size));
        }
    }

    static List<Info> list(MessagePart payload) {
        List<Info> out = new ArrayList<>();
        for (MessagePart p : parts(payload)) out.add(info(p));
        return out;
    }

    /** The attachment whose part id or file name (any case) is {@code wanted}. */
    static MessagePart find(MessagePart payload, String wanted) {
        if (wanted == null || wanted.isBlank()) throw new IllegalArgumentException("Say which attachment: its file name or part id.");
        String w = wanted.trim();
        List<MessagePart> all = parts(payload);
        for (MessagePart p : all) if (w.equals(p.getPartId())) return p;
        List<MessagePart> byName = all.stream().filter(p -> p.getFilename().equalsIgnoreCase(w)).toList();
        if (byName.size() == 1) return byName.get(0);
        String names = all.isEmpty() ? "none" : String.join("; ", all.stream().map(p -> info(p).describe()).toList());
        if (byName.size() > 1) {
            throw new IllegalArgumentException("Several attachments are called \"" + w + "\"; use the part id instead: " + names);
        }
        throw new IllegalArgumentException("No attachment \"" + w + "\" in this message. Attachments: " + names);
    }

    private static List<MessagePart> parts(MessagePart payload) {
        List<MessagePart> out = new ArrayList<>();
        walk(payload, out);
        return out;
    }

    private static void walk(MessagePart p, List<MessagePart> out) {
        if (p == null) return;
        if (p.getFilename() != null && !p.getFilename().isEmpty()) out.add(p);
        if (p.getParts() != null) p.getParts().forEach(c -> walk(c, out));
    }

    private static Info info(MessagePart p) {
        long size = p.getBody() != null && p.getBody().getSize() != null ? p.getBody().getSize() : 0;
        return new Info(p.getPartId(), p.getFilename(), mimeType(p.getMimeType(), p.getFilename()), size);
    }

    /** Gmail often labels files application/octet-stream; fall back to the file extension. */
    static String mimeType(String declared, String filename) {
        if (declared != null && !declared.isBlank() && !declared.equalsIgnoreCase("application/octet-stream")) {
            return declared.toLowerCase(Locale.ROOT);
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1);
        return switch (ext) {
            case "pdf" -> "application/pdf";
            case "txt", "log" -> "text/plain";
            case "csv" -> "text/csv";
            case "md" -> "text/markdown";
            case "html", "htm" -> "text/html";
            case "json" -> "application/json";
            case "xml" -> "application/xml";
            case "ics" -> "text/calendar";
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            case "gif" -> "image/gif";
            case "webp" -> "image/webp";
            case "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
            case "zip" -> "application/zip";
            default -> "application/octet-stream";
        };
    }

    static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return "%.0f KB".formatted(bytes / 1024.0);
        return "%.1f MB".formatted(bytes / (1024.0 * 1024));
    }
}
