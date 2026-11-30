package kz.kaznu.diplom.processplatform.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** SMTP delivery of notifications. An empty host switches e-mail off. */
@ConfigurationProperties("process-platform.mail")
public record MailSettings(
        @DefaultValue("") String host,
        @DefaultValue("587") int port,
        @DefaultValue("") String username,
        @DefaultValue("") String password,
        @DefaultValue("false") boolean starttls,
        @DefaultValue("no-reply@flowspace.local") String from,
        @DefaultValue("http://localhost:5173") String appUrl) {
}
