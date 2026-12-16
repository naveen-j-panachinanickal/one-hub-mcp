package dev.onehub.connectors.gmail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Decides how an attachment can be shown to Claude: as text, as an image Claude
 * can look at, or not at all (with a reason). Pure logic, no Gmail or MCP types.
 */
final class AttachmentReader {
    private AttachmentReader() {}

    static final int MAX_TEXT_CHARS = 50_000;
    /** Claude takes images up to about 5 MB once base64-encoded. */
    static final int MAX_IMAGE_BYTES = 3_750_000;
    /** Keeps memory use safe on the 1 GB free server. */
    static final int MAX_PDF_BYTES = 15 * 1024 * 1024;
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
        if (type.equals("application/pdf")) return pdf(f.data());
        return new Unreadable("files of type " + type + " can't be read as text yet");
    }

    /** Text of a PDF. Scanned PDFs have no text layer, so they come back empty with a note. */
    static Content pdf(byte[] data) {
        if (data.length > MAX_PDF_BYTES) {
            return new Unreadable("the PDF is " + Attachments.humanSize(data.length) + ", larger than the "
                    + Attachments.humanSize(MAX_PDF_BYTES) + " this hub opens");
        }
        try (PDDocument doc = Loader.loadPDF(data)) {
            String text = new PDFTextStripper().getText(doc).strip();
            if (text.isEmpty()) {
                return new Unreadable("the PDF has " + doc.getNumberOfPages()
                        + " page(s) but no text layer (probably a scan or images)");
            }
            return new Text("[PDF, " + doc.getNumberOfPages() + " page(s)]\n\n" + truncate(text));
        } catch (InvalidPasswordException e) {
            return new Unreadable("the PDF is password-protected");
        } catch (IOException e) {
            return new Unreadable("the PDF could not be read (" + e.getMessage() + ")");
        }
    }

    static String truncate(String text) {
        return text.length() > MAX_TEXT_CHARS
                ? text.substring(0, MAX_TEXT_CHARS) + "\n\n[... truncated at " + MAX_TEXT_CHARS + " characters ...]"
                : text;
    }
}
