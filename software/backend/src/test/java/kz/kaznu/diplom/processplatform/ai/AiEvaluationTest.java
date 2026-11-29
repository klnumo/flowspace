package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Offline evaluation of the text → DSL → BPMN pipeline against a real LLM. Not part of the normal test run.
 * Start it with {@code scripts/ai-eval.sh}; the reports are written outside the application code.
 *
 * <p>Variables: {@code AI_EVAL=true} enables the run, {@code AI_EVAL_OUTPUT} is the report directory,
 * {@code AI_EVAL_CASES} is an optional comma separated list of case ids, {@code AI_EVAL_PAUSE_SECONDS}
 * is the pause between cases. A second run into the same directory repeats only the missing cases and
 * those that ended with a provider error.
 */
@EnabledIfEnvironmentVariable(named = "AI_EVAL", matches = "true")
class AiEvaluationTest {

    private static final List<String> COLUMNS = List.of(
            "id", "lang", "category", "outcome", "attempts", "first_attempt_valid", "dsl_valid",
            "bpmn_deployable", "conditions_ok", "structure_ok", "user_tasks", "gateways",
            "time_s", "wait_s", "provider", "model", "first_error", "details");
    private static final int PROVIDER_ERRORS_BEFORE_STOP = 3;

    @Test
    void evaluate() throws Exception {
        AiProperties properties = AiTestSupport.properties(new StandardEnvironment());
        ProcessDraftService service = AiTestSupport.service(properties);
        Path output = Path.of(env("AI_EVAL_OUTPUT", "target/ai-eval"));
        Files.createDirectories(output.resolve("drafts"));
        Path csv = output.resolve("results.csv");
        Map<String, Map<String, String>> rows = readCsv(csv);
        List<JsonNode> cases = loadCases();
        long pauseSeconds = Long.parseLong(env("AI_EVAL_PAUSE_SECONDS", "0"));

        int providerErrorsInARow = 0;
        try (DraftChecks checks = new DraftChecks()) {
            for (JsonNode testCase : cases) {
                String id = testCase.path("id").asText();
                Map<String, String> previous = rows.get(id);
                if (previous != null && !"provider_error".equals(previous.get("outcome"))) continue;

                Map<String, String> row = runCase(service, checks, testCase, output);
                rows.put(id, row);
                writeCsv(csv, cases, rows);
                System.out.printf("AI-EVAL %s %s attempts=%s time=%ss wait=%ss %s%n", id, row.get("outcome"),
                        row.get("attempts"), row.get("time_s"), row.get("wait_s"), row.get("first_error"));

                providerErrorsInARow = "provider_error".equals(row.get("outcome")) ? providerErrorsInARow + 1 : 0;
                if (providerErrorsInARow >= PROVIDER_ERRORS_BEFORE_STOP) {
                    System.out.println("AI-EVAL stopped: the provider keeps failing (quota or network). Run again later.");
                    break;
                }
                Thread.sleep(Duration.ofSeconds(pauseSeconds).toMillis());
            }
        }
        LlmClient client = new LlmClient(org.springframework.web.client.RestClient.builder(),
                AiTestSupport.OBJECT_MAPPER, properties);
        Files.writeString(output.resolve("summary.md"),
                summary(cases, rows, properties, client), StandardCharsets.UTF_8);
        assertThat(rows).as("at least one case was evaluated").isNotEmpty();
    }

    private static Map<String, String> runCase(
            ProcessDraftService service, DraftChecks checks, JsonNode testCase, Path output) throws IOException {
        String id = testCase.path("id").asText();
        List<DraftAttempt> attempts = new ArrayList<>();
        ProcessDraftResponse draft = null;
        String outcome = "valid";
        String details = "";
        long started = System.nanoTime();
        try {
            draft = service.generate(testCase.path("description").asText(), attempts::add);
        } catch (InvalidProcessDraftException exception) {
            outcome = "invalid";
            details = exception.getMessage();
        } catch (AIProviderException exception) {
            outcome = "provider_error";
            details = exception.getMessage();
        }
        double elapsed = (System.nanoTime() - started) / 1e9;
        DraftAttempt last = attempts.isEmpty() ? null : attempts.get(attempts.size() - 1);
        double waited = last == null ? 0 : last.waitedTotal().toMillis() / 1000.0;

        Map<String, String> row = new LinkedHashMap<>();
        COLUMNS.forEach(column -> row.put(column, ""));
        row.put("id", id);
        row.put("lang", testCase.path("lang").asText());
        row.put("category", testCase.path("category").asText());
        row.put("attempts", String.valueOf(attempts.size()));
        row.put("first_attempt_valid", attempts.isEmpty() ? "" : String.valueOf(attempts.get(0).valid()));
        row.put("dsl_valid", String.valueOf(draft != null));
        // Pauses for the free tier rate limit are not model latency and are reported separately.
        row.put("time_s", decimal(Math.max(0, elapsed - waited)));
        row.put("wait_s", decimal(waited));
        if (last != null) {
            row.put("provider", last.provider());
            row.put("model", last.model());
        }
        row.put("first_error", attempts.isEmpty() || attempts.get(0).valid() ? "" : shorten(attempts.get(0).error()));

        if (draft != null) {
            JsonNode dsl = draft.dsl();
            String deploymentError = checks.deploymentError(draft.bpmnXml());
            List<String> conditionProblems = DraftChecks.conditionProblems(dsl);
            int tasks = DraftChecks.count(dsl, "userTask");
            int gateways = DraftChecks.count(dsl, "exclusiveGateway");
            row.put("bpmn_deployable", String.valueOf(deploymentError == null));
            row.put("conditions_ok", String.valueOf(conditionProblems.isEmpty()));
            row.put("structure_ok", String.valueOf(tasks >= testCase.path("minTasks").asInt()
                    && gateways >= testCase.path("minGateways").asInt()));
            row.put("user_tasks", String.valueOf(tasks));
            row.put("gateways", String.valueOf(gateways));
            details = Stream.concat(Stream.ofNullable(deploymentError), conditionProblems.stream())
                    .collect(Collectors.joining(" "));
            Files.writeString(output.resolve("drafts").resolve(id + ".json"),
                    AiTestSupport.OBJECT_MAPPER.writerWithDefaultPrettyPrinter().writeValueAsString(dsl),
                    StandardCharsets.UTF_8);
            Files.writeString(output.resolve("drafts").resolve(id + ".bpmn"), draft.bpmnXml(), StandardCharsets.UTF_8);
        }
        row.put("outcome", outcome);
        row.put("details", shorten(details));
        return row;
    }

    private static List<JsonNode> loadCases() throws IOException {
        List<String> only = Stream.of(env("AI_EVAL_CASES", "").split(","))
                .map(String::trim).filter(id -> !id.isEmpty()).toList();
        try (InputStream input = new ClassPathResource("ai-eval/cases.json").getInputStream()) {
            List<JsonNode> cases = AiTestSupport.OBJECT_MAPPER.readValue(input, new TypeReference<>() { });
            return cases.stream()
                    .filter(testCase -> only.isEmpty() || only.contains(testCase.path("id").asText()))
                    .toList();
        }
    }

    private static String summary(
            List<JsonNode> cases, Map<String, Map<String, String>> rows, AiProperties properties, LlmClient client) {
        List<Map<String, String>> all = cases.stream()
                .map(testCase -> rows.get(testCase.path("id").asText()))
                .filter(row -> row != null)
                .toList();
        List<Map<String, String>> done = all.stream()
                .filter(row -> !"provider_error".equals(row.get("outcome")))
                .toList();
        List<Map<String, String>> valid = done.stream().filter(is("dsl_valid")).toList();

        StringBuilder text = new StringBuilder("# Оценка AI-конвейера «описание → DSL → BPMN»\n\n");
        text.append("Файл создан автоматически харнессом `AiEvaluationTest`, данные по случаям: `results.csv`.\n\n")
                .append("- Дата отчёта: ")
                .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append('\n')
                .append("- Цепочка провайдеров: ").append(String.join(" → ", client.providerNames()))
                .append("; основная модель: `").append(client.primaryModel()).append("`\n")
                .append("- Ответившие модели: ").append(done.stream()
                        .map(row -> "`" + row.get("provider") + " / " + row.get("model") + "`")
                        .distinct().collect(Collectors.joining(", "))).append('\n')
                .append("- Максимум исправлений: ").append(properties.maxCorrections()).append('\n')
                .append("- Случаев в наборе: ").append(cases.size()).append("; оценено: ").append(done.size())
                .append("; не оценено из-за ошибки провайдера: ").append(all.size() - done.size()).append("\n\n");

        text.append("## Метрики\n\n| Метрика | Значение |\n|---|---|\n")
                .append(metric("Валидный DSL с первой попытки", done, is("first_attempt_valid")))
                .append(metric("Валидный DSL после самокоррекции", done, is("dsl_valid")))
                .append(metric("BPMN развёрнут в Flowable", done, is("bpmn_deployable")))
                .append(metric("Условия шлюзов исполнимы (от валидных)", valid, is("conditions_ok")))
                .append(metric("Ожидаемая структура: минимум задач и шлюзов (от валидных)", valid, is("structure_ok")))
                .append(metric("Всё вместе: развёртывание, условия и структура", done,
                        is("bpmn_deployable").and(is("conditions_ok")).and(is("structure_ok"))));
        if (!done.isEmpty()) {
            List<Double> times = done.stream().map(row -> Double.parseDouble(row.get("time_s"))).sorted().toList();
            double attempts = done.stream().mapToInt(row -> Integer.parseInt(row.get("attempts"))).average().orElse(0);
            double waited = done.stream().mapToDouble(row -> Double.parseDouble(row.get("wait_s"))).sum();
            double median = (times.get((times.size() - 1) / 2) + times.get(times.size() / 2)) / 2;
            text.append("| Среднее число ответов модели на случай | ").append(decimal(attempts)).append(" |\n")
                    .append("| Время на случай без пауз лимита, медиана / максимум | ")
                    .append(decimal(median)).append(" с / ").append(decimal(times.get(times.size() - 1)))
                    .append(" с |\n")
                    .append("| Суммарные паузы из-за лимита провайдера | ").append(decimal(waited)).append(" с |\n");
        }

        text.append("\n## Число ответов модели\n\n| Ответов | Случаев | Из них с валидным DSL |\n|---|---|---|\n");
        done.stream().map(row -> Integer.parseInt(row.get("attempts"))).distinct().sorted().forEach(number -> {
            List<Map<String, String>> group = done.stream()
                    .filter(row -> Integer.parseInt(row.get("attempts")) == number).toList();
            text.append("| ").append(number).append(" | ").append(group.size()).append(" | ")
                    .append(group.stream().filter(is("dsl_valid")).count()).append(" |\n");
        });

        group(text, "Язык", done, row -> row.get("lang"));
        group(text, "Категория", done, row -> row.get("category"));

        text.append("\n## Случаи с замечаниями\n\n| ID | Итог | Первая ошибка | Итоговые замечания |\n|---|---|---|---|\n");
        all.stream()
                .filter(row -> !row.get("first_error").isEmpty() || !row.get("details").isEmpty()
                        || "false".equals(row.get("structure_ok")))
                .forEach(row -> text.append("| ").append(row.get("id")).append(" | ").append(row.get("outcome"))
                        .append("false".equals(row.get("structure_ok")) ? " (структура меньше ожидаемой)" : "")
                        .append(" | ").append(cell(row.get("first_error")))
                        .append(" | ").append(cell(row.get("details"))).append(" |\n"));

        text.append("\n## Ограничения\n\n")
                .append("Описания синтетические и составлены вместе с конвейером. Проверки автоматические: ")
                .append("схема и граф DSL, развёртывание BPMN в Flowable (H2 в памяти), переменные условий, ")
                .append("минимальное число задач и шлюзов. Соответствие смысла описанию не проверялось и требует ")
                .append("ручного просмотра `drafts/`. Один прогон на случай; ответы модели не детерминированы.\n");
        return text.toString();
    }

    private static void group(
            StringBuilder text, String title, List<Map<String, String>> rows,
            Function<Map<String, String>, String> key) {
        text.append("\n## ").append(title).append("\n\n| ").append(title)
                .append(" | Случаев | Валидный DSL с первой попытки | Валидный DSL | Развёрнут | Структура |\n")
                .append("|---|---|---|---|---|---|\n");
        rows.stream().collect(Collectors.groupingBy(key, LinkedHashMap::new, Collectors.toList()))
                .forEach((name, group) -> text.append("| ").append(name).append(" | ").append(group.size())
                        .append(" | ").append(group.stream().filter(is("first_attempt_valid")).count())
                        .append(" | ").append(group.stream().filter(is("dsl_valid")).count())
                        .append(" | ").append(group.stream().filter(is("bpmn_deployable")).count())
                        .append(" | ").append(group.stream().filter(is("structure_ok")).count())
                        .append(" |\n"));
    }

    private static Predicate<Map<String, String>> is(String column) {
        return row -> "true".equals(row.get(column));
    }

    private static String metric(String name, List<Map<String, String>> rows, Predicate<Map<String, String>> test) {
        long passed = rows.stream().filter(test).count();
        String share = rows.isEmpty() ? "нет данных"
                : "%d из %d (%s%%)".formatted(passed, rows.size(), decimal(100.0 * passed / rows.size()));
        return "| " + name + " | " + share + " |\n";
    }

    private static String cell(String value) {
        return value.replace("|", "\\|");
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private static String shorten(String value) {
        if (value == null) return "";
        String line = value.replaceAll("\\s+", " ").trim()
                // Provider error bodies may carry an account identifier.
                .replaceAll("org_[A-Za-z0-9]+", "org_[redacted]");
        return line.length() > 400 ? line.substring(0, 400) + "…" : line;
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void writeCsv(Path file, List<JsonNode> cases, Map<String, Map<String, String>> rows)
            throws IOException {
        StringBuilder text = new StringBuilder(String.join(",", COLUMNS)).append('\n');
        List<String> order = new ArrayList<>(cases.stream().map(c -> c.path("id").asText()).toList());
        // Rows of cases outside the current filter are kept.
        rows.keySet().stream().filter(id -> !order.contains(id)).forEach(order::add);
        for (String id : order) {
            Map<String, String> row = rows.get(id);
            if (row == null) continue;
            text.append(COLUMNS.stream()
                    .map(column -> "\"" + row.getOrDefault(column, "").replace("\"", "\"\"") + "\"")
                    .collect(Collectors.joining(","))).append('\n');
        }
        Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
    }

    private static Map<String, Map<String, String>> readCsv(Path file) throws IOException {
        Map<String, Map<String, String>> rows = new LinkedHashMap<>();
        if (!Files.exists(file)) return rows;
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
            List<String> values = new ArrayList<>();
            StringBuilder value = new StringBuilder();
            boolean quoted = false;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (c == '"' && quoted && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    value.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = !quoted;
                } else if (c == ',' && !quoted) {
                    values.add(value.toString());
                    value.setLength(0);
                } else {
                    value.append(c);
                }
            }
            values.add(value.toString());
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 0; i < COLUMNS.size() && i < values.size(); i++) row.put(COLUMNS.get(i), values.get(i));
            rows.put(row.get("id"), row);
        }
        return rows;
    }
}
