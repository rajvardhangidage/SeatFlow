package com.seatflow.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.ServerSocket;
import java.net.Socket;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** The SMTP timeouts in application.yml must stop a hung mail server from freezing the consumer. */
class MailTimeoutTest {

    private static Properties smtpPropertiesFromApplicationYml() {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        Properties all = yaml.getObject();
        Properties smtp = new Properties();
        // The YAML loader writes these keys as "spring.mail.properties.[mail.smtp.timeout]"; keep the part in brackets.
        java.util.regex.Pattern key = java.util.regex.Pattern.compile("^spring\\.mail\\.properties\\.?\\[(.+)]$");
        // Numbers come back as Integer, which stringPropertyNames() would skip, so walk every key.
        all.forEach((k, v) -> {
            var m = key.matcher(String.valueOf(k));
            if (m.matches()) {
                smtp.setProperty(m.group(1), String.valueOf(v));
            }
        });
        return smtp;
    }

    @Test
    void timeoutsAreConfigured() {
        assertThat(smtpPropertiesFromApplicationYml())
                .containsKeys("mail.smtp.connectiontimeout", "mail.smtp.timeout", "mail.smtp.writetimeout");
    }

    @Test
    void aMailServerThatNeverAnswersFailsTheSendInsteadOfHanging() throws Exception {
        // Accepts the connection, then never sends its greeting: a hung SMTP server.
        try (ServerSocket hung = new ServerSocket(0)) {
            Thread acceptor = Thread.ofVirtual().start(() -> {
                try (Socket ignored = hung.accept()) {
                    Thread.sleep(60_000);
                } catch (Exception e) {
                    // test finished
                }
            });
            JavaMailSenderImpl sender = new JavaMailSenderImpl();
            sender.setHost("localhost");
            sender.setPort(hung.getLocalPort());
            sender.setJavaMailProperties(smtpPropertiesFromApplicationYml());
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom("no-reply@seatflow.local");
            mail.setTo("player@example.com");
            mail.setSubject("test");
            mail.setText("test");

            assertTimeoutPreemptively(Duration.ofSeconds(15), () ->
                    assertThatThrownBy(() -> sender.send(mail)).isInstanceOf(MailException.class));
            acceptor.interrupt();
        }
    }
}
