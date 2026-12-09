package com.toefly.notification.adapter.out.mail;

import com.toefly.notification.application.port.out.EmailSenderPort.EmailMessage;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The TOEFLY email (docs/00-README.md §7): the logo with "FLY" in brand-500, ink text on white, one brand-700 button,
 * and the unsubscribe link in the footer. Tables and inline styles, because mail clients ignore style sheets.
 */
final class EmailLayout {

    private EmailLayout() {}

    static String text(EmailMessage message) {
        StringBuilder text = new StringBuilder();
        text.append(greeting(message.toName()))
                .append("\n\n")
                .append(message.body())
                .append("\n");
        if (message.actionUrl() != null) {
            text.append("\n")
                    .append(message.actionLabel())
                    .append(": ")
                    .append(message.actionUrl())
                    .append("\n");
        }
        text.append("\n-- \nTOEFLY, TOEFL iBT preparation\n");
        if (message.unsubscribePage() != null) {
            text.append("Unsubscribe from these emails: ")
                    .append(message.unsubscribePage())
                    .append("\n");
        }
        return text.toString();
    }

    static String html(EmailMessage message) {
        StringBuilder paragraphs = new StringBuilder();
        for (String paragraph : paragraphs(message.body())) {
            paragraphs
                    .append("<p style=\"margin:0 0 16px;font-size:16px;line-height:24px;color:#14231A\">")
                    .append(escape(paragraph).replace("\n", "<br>"))
                    .append("</p>");
        }
        String button = message.actionUrl() == null
                ? ""
                : "<table role=\"presentation\" cellspacing=\"0\" cellpadding=\"0\" style=\"margin:8px 0 24px\"><tr>"
                        + "<td style=\"border-radius:12px;background:#0F7D4D\">"
                        + "<a href=\"" + escape(message.actionUrl())
                        + "\" style=\"display:inline-block;padding:12px 20px;"
                        + "font-size:16px;font-weight:600;color:#FFFFFF;text-decoration:none;border-radius:12px\">"
                        + escape(message.actionLabel()) + "</a></td></tr></table>";
        String unsubscribe = message.unsubscribePage() == null
                ? ""
                : "<br><a href=\"" + escape(message.unsubscribePage())
                        + "\" style=\"color:#5B6B61;text-decoration:underline\">Unsubscribe from these emails</a>";
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + escape(message.subject()) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#F4F8F5;font-family:Inter,-apple-system,Segoe UI,"
                + "Roboto,Helvetica,Arial,sans-serif\">"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" "
                + "style=\"background:#F4F8F5;padding:24px 12px\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\" "
                + "style=\"max-width:560px;background:#FFFFFF;border:1px solid #DCE4DF;border-radius:16px\">"
                + "<tr><td style=\"padding:24px 32px 0;font-size:22px;font-weight:700;letter-spacing:-0.3px;"
                + "color:#14231A\">TOE<span style=\"color:#04AC6A\">FLY</span></td></tr>"
                + "<tr><td style=\"padding:20px 32px 8px\">"
                + "<h1 style=\"margin:0 0 16px;font-size:22px;line-height:28px;color:#14231A\">"
                + escape(message.subject()) + "</h1>"
                + "<p style=\"margin:0 0 16px;font-size:16px;line-height:24px;color:#14231A\">"
                + escape(greeting(message.toName())) + "</p>"
                + paragraphs + button + "</td></tr>"
                + "<tr><td style=\"padding:16px 32px 24px;border-top:1px solid #EAF0EC;font-size:13px;line-height:20px;"
                + "color:#5B6B61\">TOEFLY, TOEFL iBT preparation. You get this email because of your notification "
                + "settings." + unsubscribe + "</td></tr>"
                + "</table></td></tr></table></body></html>";
    }

    static String greeting(@Nullable String name) {
        return name == null || name.isBlank() ? "Hi," : "Hi " + name.strip() + ",";
    }

    static List<String> paragraphs(String body) {
        List<String> parts = new ArrayList<>();
        for (String part : body.split("\\n\\s*\\n")) {
            if (!part.isBlank()) {
                parts.add(part.strip());
            }
        }
        return parts;
    }

    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
