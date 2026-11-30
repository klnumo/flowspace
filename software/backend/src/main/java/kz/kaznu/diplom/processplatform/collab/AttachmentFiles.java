package kz.kaznu.diplom.processplatform.collab;

import java.util.Locale;
import java.util.Map;

/** File names, types and the metadata stored in the Flowable attachment description. */
public final class AttachmentFiles {

    private static final String GENERATED = "GENERATED";
    private static final String UPLOADED = "USER";

    /** Allowed extensions; the content type is derived from the name, never taken from the client. */
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("pdf", "application/pdf"),
            Map.entry("png", "image/png"),
            Map.entry("jpg", "image/jpeg"),
            Map.entry("jpeg", "image/jpeg"),
            Map.entry("gif", "image/gif"),
            Map.entry("txt", "text/plain"),
            Map.entry("csv", "text/csv"),
            Map.entry("doc", "application/msword"),
            Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
            Map.entry("xls", "application/vnd.ms-excel"),
            Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
            Map.entry("ppt", "application/vnd.ms-powerpoint"),
            Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
            Map.entry("odt", "application/vnd.oasis.opendocument.text"),
            Map.entry("ods", "application/vnd.oasis.opendocument.spreadsheet"));

    private AttachmentFiles() {
    }

    /** The last path segment without control characters, at most 200 characters; empty when nothing remains. */
    public static String cleanName(String original) {
        if (original == null) return "";
        String name = original.substring(Math.max(original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1)
                .replaceAll("[\\p{Cntrl}\\p{Cf}<>:\"|?*]", "")
                .strip();
        while (name.startsWith(".")) name = name.substring(1);
        return name.length() <= 200 ? name : name.substring(name.length() - 200);
    }

    /** Content type for an allowed file name, or null when the extension is not accepted. */
    public static String contentType(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? null : TYPES.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    public static String describe(boolean generated, long size) {
        return (generated ? GENERATED : UPLOADED) + ";" + size;
    }

    static boolean isGenerated(String description) {
        return description != null && description.startsWith(GENERATED);
    }

    static long size(String description) {
        if (description == null) return 0;
        try {
            return Long.parseLong(description.substring(description.indexOf(';') + 1));
        } catch (NumberFormatException exception) {
            return 0;
        }
    }
}
