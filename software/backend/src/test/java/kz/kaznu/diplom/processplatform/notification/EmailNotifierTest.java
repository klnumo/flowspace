package kz.kaznu.diplom.processplatform.notification;

import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sends through a minimal local SMTP server: no external service is contacted. */
class EmailNotifierTest {

    @Test
    void deliversAMessageOverSmtp() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> received = CompletableFuture.supplyAsync(() -> accept(server));
            EmailNotifier notifier = new EmailNotifier(new MailSettings(
                    "localhost", server.getLocalPort(), "", "", false, "from@example.local", "http://ui.test"));
            assertTrue(notifier.isEnabled());

            notifier.send("to@example.local", "en", new NotificationMessage(
                    NotificationType.TASK_ASSIGNED, "Review\r\nBcc: evil@example.local", null, "1", "2"));

            String session = received.get(10, TimeUnit.SECONDS);
            notifier.shutdown();
            assertTrue(session.contains("RCPT TO:<to@example.local>"), session);
            assertTrue(session.contains("Subject: [Flowspace] A task was assigned to you"), session);
            assertTrue(session.contains("Open the platform: http://ui.test"), session);
            assertFalse(session.contains("RCPT TO:<evil@example.local>"), session);
            String headers = session.substring(session.indexOf("DATA\n"), session.indexOf("\n\n"));
            assertFalse(headers.contains("\nBcc:"), headers);
        }
    }

    @Test
    void doesNothingWithoutAHost() {
        EmailNotifier notifier = new EmailNotifier(
                new MailSettings("", 25, "", "", false, "from@example.local", "http://ui.test"));
        assertFalse(notifier.isEnabled());
        notifier.send("to@example.local", "ru",
                new NotificationMessage(NotificationType.TASK_ASSIGNED, "x", null, null, null));
    }

    private static String accept(ServerSocket server) {
        StringBuilder session = new StringBuilder();
        try (Socket socket = server.accept();
             BufferedReader in = new BufferedReader(
                     new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), false, StandardCharsets.US_ASCII)) {
            reply(out, "220 test");
            boolean data = false;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                session.append(line).append('\n');
                if (data) {
                    if (line.equals(".")) {
                        data = false;
                        reply(out, "250 stored");
                    }
                } else if (line.startsWith("DATA")) {
                    data = true;
                    reply(out, "354 go ahead");
                } else if (line.startsWith("QUIT")) {
                    reply(out, "221 bye");
                    break;
                } else {
                    reply(out, "250 ok");
                }
            }
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
        return session.toString();
    }

    private static void reply(PrintWriter out, String line) {
        out.print(line + "\r\n");
        out.flush();
    }
}
