package kz.kaznu.diplom.processplatform.notification;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Sends notification e-mails on a background thread. Delivery is best effort: a failure is logged (without the
 * address or the text) and the notification stays available in the application.
 */
@Component
@EnableConfigurationProperties(MailSettings.class)
public class EmailNotifier {

    private static final Logger LOG = LoggerFactory.getLogger(EmailNotifier.class);
    private static final int QUEUE_LIMIT = 1000;

    private static final Map<NotificationType, String[]> TITLES = Map.of(
            NotificationType.TASK_ASSIGNED, new String[]{"Вам назначена задача", "Сізге тапсырма берілді", "A task was assigned to you"},
            NotificationType.TASK_AVAILABLE, new String[]{"Новая задача для вашей группы", "Тобыңызға жаңа тапсырма", "New task for your group"},
            NotificationType.TASK_OVERDUE, new String[]{"Задача просрочена", "Тапсырманың мерзімі өтті", "Task is overdue"},
            NotificationType.TASK_ESCALATED, new String[]{"Эскалация просроченной задачи", "Мерзімі өткен тапсырма эскалацияланды", "Overdue task escalated"},
            NotificationType.TASK_DELEGATED, new String[]{"Вам делегировали задачу", "Сізге тапсырма табысталды", "A task was delegated to you"},
            NotificationType.TASK_RETURNED, new String[]{"Делегированную задачу вернули", "Табысталған тапсырма қайтарылды", "A delegated task was returned"},
            NotificationType.COMMENT_ADDED, new String[]{"Новый комментарий к задаче", "Тапсырмаға жаңа пікір", "New comment on a task"},
            NotificationType.PROCESS_MESSAGE, new String[]{"Сообщение процесса", "Процесс хабарламасы", "Process message"},
            NotificationType.DOCUMENT_READY, new String[]{"Документ готов", "Құжат дайын", "Document is ready"});

    private final MailSettings settings;
    private final JavaMailSenderImpl sender;
    private final ThreadPoolExecutor executor;

    public EmailNotifier(MailSettings settings) {
        this.settings = settings;
        // Not exposed as a bean on purpose: an unreachable SMTP server must not turn the health check red.
        this.sender = settings.host().isBlank() ? null : createSender(settings);
        this.executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(QUEUE_LIMIT),
                task -> {
                    Thread thread = new Thread(task, "notification-mail");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    public boolean isEnabled() {
        return sender != null;
    }

    void send(String address, String language, NotificationMessage message) {
        if (!isEnabled() || address == null || address.isBlank()) return;
        SimpleMailMessage mail = compose(address, language, message);
        try {
            executor.execute(() -> {
                try {
                    sender.send(mail);
                } catch (RuntimeException exception) {
                    LOG.warn("Notification e-mail of type {} was not sent: {}",
                            message.type(), exception.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException exception) {
            LOG.warn("Notification e-mail of type {} dropped: the mail queue is full", message.type());
        }
    }

    private SimpleMailMessage compose(String address, String language, NotificationMessage message) {
        int index = "kk".equals(language) ? 1 : "en".equals(language) ? 2 : 0;
        String title = TITLES.get(message.type())[index];
        String subject = message.subject().replaceAll("[\\r\\n]+", " ");
        StringBuilder body = new StringBuilder(title).append("\n\n").append(subject).append('\n');
        if (message.message() != null && !message.message().isBlank()) {
            body.append('\n').append(message.message()).append('\n');
        }
        String open = index == 1 ? "Платформаны ашу" : index == 2 ? "Open the platform" : "Открыть платформу";
        body.append('\n').append(open).append(": ").append(settings.appUrl()).append('\n');
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(settings.from());
        mail.setTo(address);
        mail.setSubject("[Flowspace] " + title + ": " + subject);
        mail.setText(body.toString());
        return mail;
    }

    private static JavaMailSenderImpl createSender(MailSettings settings) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(settings.host());
        sender.setPort(settings.port());
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        Properties properties = sender.getJavaMailProperties();
        if (!settings.username().isBlank()) {
            sender.setUsername(settings.username());
            sender.setPassword(settings.password());
            properties.setProperty("mail.smtp.auth", "true");
        }
        if (settings.starttls()) {
            properties.setProperty("mail.smtp.starttls.enable", "true");
            properties.setProperty("mail.smtp.starttls.required", "true");
        }
        properties.setProperty("mail.smtp.connectiontimeout", "5000");
        properties.setProperty("mail.smtp.timeout", "5000");
        properties.setProperty("mail.smtp.writetimeout", "5000");
        return sender;
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException exception) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
