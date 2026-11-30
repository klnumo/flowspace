package kz.kaznu.diplom.processplatform.collab;

public class AttachmentTooLargeException extends RuntimeException {
    public AttachmentTooLargeException(long maxBytes) {
        super("Файл слишком большой: максимум " + (maxBytes / (1024 * 1024)) + " МБ.");
    }
}
