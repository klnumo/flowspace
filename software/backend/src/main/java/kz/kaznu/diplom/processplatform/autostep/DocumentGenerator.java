package kz.kaznu.diplom.processplatform.autostep;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds PDF documents from process data. The bundled DejaVu fonts cover Russian and Kazakh letters.
 * Every document states that it was produced by a study prototype and has no legal force.
 */
@Component
public class DocumentGenerator {

    public static final String STUDY_CERTIFICATE = "studyCertificate";
    public static final String SUMMARY = "summary";

    private static final ZoneId ZONE = ZoneId.of("Asia/Almaty");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    /** Variables the platform itself maintains. */
    private static final Set<String> INTERNAL = Set.of("initiator", "documentAttachmentId", "checkMessage");
    private static final int MAX_VARIABLES = 100;
    private static final int MAX_VALUE = 2000;

    /**
     * @param participants name of the person by the name of the task they held
     */
    public record Request(
            String template,
            String processName,
            String instanceId,
            String initiatorName,
            Map<String, Object> variables,
            Map<String, String> participants) {
    }

    public String fileName(Request request) {
        String base = STUDY_CERTIFICATE.equals(request.template())
                ? "Справка об обучении"
                : "Итог процесса " + (request.processName() == null ? "" : request.processName());
        if (base.length() > 120) base = base.substring(0, 120);
        return base.strip() + " " + shortId(request.instanceId()) + ".pdf";
    }

    public byte[] generate(Request request) {
        try (PDDocument document = new PDDocument();
             InputStream regularFont = new ClassPathResource("fonts/DejaVuSans.ttf").getInputStream();
             InputStream boldFont = new ClassPathResource("fonts/DejaVuSans-Bold.ttf").getInputStream();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            PDFont regular = PDType0Font.load(document, regularFont);
            PDFont bold = PDType0Font.load(document, boldFont);
            try (Writer writer = new Writer(document, regular, bold)) {
                if (STUDY_CERTIFICATE.equals(request.template())) {
                    studyCertificate(writer, request);
                } else {
                    summary(writer, request);
                }
                writer.gap(28);
                writer.text("Сформировано автоматически учебным прототипом Flowspace. "
                        + "Документ не имеет юридической силы.", false, 9);
                writer.text("Flowspace оқу прототипі автоматты түрде құрастырды. "
                        + "Құжаттың заңдық күші жоқ.", false, 9);
            }
            document.save(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void studyCertificate(Writer writer, Request request) throws IOException {
        writer.centered("СПРАВКА ОБ ОБУЧЕНИИ", 18);
        writer.centered("ОҚУ ТУРАЛЫ АНЫҚТАМА", 13);
        writer.gap(18);
        writer.text("№ " + shortId(request.instanceId()) + " · "
                + LocalDate.now(ZONE).format(DATE), false, 11);
        writer.gap(14);
        String name = value(request.variables().get("fullName"));
        if (name.isBlank()) name = request.initiatorName() == null ? "—" : request.initiatorName();
        writer.text("Выдана: " + name, true, 13);
        line(writer, "Факультет", request.variables().get("faculty"));
        line(writer, "Курс", request.variables().get("course"));
        writer.gap(6);
        writer.text("Настоящая справка подтверждает, что заявка на получение справки об обучении "
                + "рассмотрена и согласована указанными ниже сотрудниками.", false, 12);
        line(writer, "Место предъявления", request.variables().get("place"));
        participants(writer, request);
    }

    private void summary(Writer writer, Request request) throws IOException {
        writer.centered(request.processName() == null ? "Итог процесса" : request.processName(), 16);
        writer.gap(14);
        writer.text("Экземпляр: " + request.instanceId(), false, 10);
        writer.text("Дата: " + LocalDate.now(ZONE).format(DATE), false, 10);
        if (request.initiatorName() != null) writer.text("Инициатор: " + request.initiatorName(), false, 10);
        writer.gap(12);
        writer.text("Данные процесса", true, 12);
        int count = 0;
        for (Map.Entry<String, Object> variable : request.variables().entrySet()) {
            if (INTERNAL.contains(variable.getKey())) continue;
            if (++count > MAX_VARIABLES) break;
            writer.text(variable.getKey() + ": " + value(variable.getValue()), false, 11);
        }
        if (count == 0) writer.text("—", false, 11);
        participants(writer, request);
    }

    private void participants(Writer writer, Request request) throws IOException {
        if (request.participants().isEmpty()) return;
        writer.gap(14);
        writer.text("Участники", true, 12);
        for (Map.Entry<String, String> participant : request.participants().entrySet()) {
            writer.text(participant.getKey() + " — " + participant.getValue(), false, 11);
        }
    }

    private static void line(Writer writer, String label, Object raw) throws IOException {
        String text = value(raw);
        if (!text.isBlank()) writer.text(label + ": " + text, false, 12);
    }

    private static String value(Object raw) {
        if (raw == null) return "";
        if (raw instanceof Boolean flag) return flag ? "да" : "нет";
        String text = raw.toString();
        return text.length() <= MAX_VALUE ? text : text.substring(0, MAX_VALUE) + "…";
    }

    private static String shortId(String instanceId) {
        return instanceId.length() <= 8 ? instanceId : instanceId.substring(0, 8);
    }

    /** Lays out wrapped lines on A4 pages. */
    private static final class Writer implements AutoCloseable {
        private static final float MARGIN = 62;
        private final PDDocument document;
        private final PDFont regular;
        private final PDFont bold;
        private final float width = PDRectangle.A4.getWidth() - 2 * MARGIN;
        private PDPageContentStream stream;
        private float y;

        Writer(PDDocument document, PDFont regular, PDFont bold) throws IOException {
            this.document = document;
            this.regular = regular;
            this.bold = bold;
            newPage();
        }

        void gap(float height) {
            y -= height;
        }

        void centered(String text, float size) throws IOException {
            for (String line : wrap(printable(bold, text), bold, size)) {
                float x = MARGIN + (width - textWidth(bold, line, size)) / 2;
                draw(line, bold, size, x);
            }
        }

        void text(String text, boolean strong, float size) throws IOException {
            PDFont font = strong ? bold : regular;
            for (String line : wrap(printable(font, text), font, size)) {
                draw(line, font, size, MARGIN);
            }
        }

        private void draw(String line, PDFont font, float size, float x) throws IOException {
            if (y - size < MARGIN) newPage();
            y -= size * 1.45f;
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, y);
            stream.showText(line);
            stream.endText();
        }

        private void newPage() throws IOException {
            if (stream != null) stream.close();
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = PDRectangle.A4.getHeight() - MARGIN;
        }

        private List<String> wrap(String text, PDFont font, float size) throws IOException {
            List<String> lines = new ArrayList<>();
            StringBuilder line = new StringBuilder();
            for (String word : text.split(" ")) {
                if (!line.isEmpty() && textWidth(font, line + " " + word, size) > width) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                if (!line.isEmpty()) line.append(' ');
                for (int codePoint : word.codePoints().toArray()) {
                    // A single word longer than the line is cut where it overflows.
                    if (!line.isEmpty()
                            && textWidth(font, line + Character.toString(codePoint), size) > width) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    line.appendCodePoint(codePoint);
                }
            }
            if (!line.isEmpty()) lines.add(line.toString());
            return lines;
        }

        private static float textWidth(PDFont font, String text, float size) throws IOException {
            return font.getStringWidth(text) / 1000 * size;
        }

        /** Control characters become spaces, characters the font cannot draw become "?". */
        private static String printable(PDFont font, String text) {
            StringBuilder result = new StringBuilder(text.length());
            text.codePoints().forEach(codePoint -> {
                if (Character.isISOControl(codePoint)) {
                    result.append(' ');
                    return;
                }
                try {
                    font.encode(Character.toString(codePoint));
                    result.appendCodePoint(codePoint);
                } catch (IOException | IllegalArgumentException unsupported) {
                    result.append('?');
                }
            });
            return result.toString();
        }

        @Override
        public void close() throws IOException {
            if (stream != null) stream.close();
        }
    }
}
