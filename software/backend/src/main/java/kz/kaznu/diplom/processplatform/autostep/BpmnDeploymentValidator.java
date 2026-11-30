package kz.kaznu.diplom.processplatform.autostep;

import kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException;
import org.flowable.bpmn.converter.BpmnXMLConverter;
import org.flowable.bpmn.model.Activity;
import org.flowable.bpmn.model.BpmnModel;
import org.flowable.bpmn.model.BusinessRuleTask;
import org.flowable.bpmn.model.FlowElement;
import org.flowable.bpmn.model.FlowElementsContainer;
import org.flowable.bpmn.model.ImplementationType;
import org.flowable.bpmn.model.Process;
import org.flowable.bpmn.model.ScriptTask;
import org.flowable.bpmn.model.SendTask;
import org.flowable.bpmn.model.ServiceTask;
import org.flowable.bpmn.model.UserTask;
import org.flowable.common.engine.api.io.InputStreamProvider;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Rejects diagrams that would run code of the author's choice on the server: scripts, Java classes, shell, mail
 * and HTTP tasks, listeners, and expressions that call methods. Also checks the settings of automatic steps and
 * escalations. Runs before deployment.
 */
@Component
public class BpmnDeploymentValidator {

    private static final String BPMN_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final Pattern FORBIDDEN = Pattern.compile("\\bclass\\b|\\[|->");
    /** Characters after which "(" only groups a sub-expression. */
    private static final String BEFORE_GROUP = "{(+-*/%=<>!&|?:,";
    private static final Set<String> OPERATORS = Set.of(
            "and", "or", "not", "eq", "ne", "lt", "gt", "le", "ge", "empty", "div", "mod");
    private static final Pattern VARIABLE = Pattern.compile("^[A-Za-z_][A-Za-z0-9_]{0,63}$");

    public void validate(String xml) {
        checkExpressions(parseDocument(xml));
        BpmnModel model;
        try {
            byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
            InputStreamProvider provider = () -> new ByteArrayInputStream(bytes);
            model = new BpmnXMLConverter().convertToBpmnModel(provider, false, true);
        } catch (RuntimeException exception) {
            throw new InvalidProcessDefinitionException("Файл BPMN не удалось разобрать.");
        }
        for (Process process : model.getProcesses()) {
            if (!process.getExecutionListeners().isEmpty() || !process.getEventListeners().isEmpty()) {
                throw forbidden("слушатели (listeners) процесса");
            }
            checkElements(process);
        }
    }

    private void checkElements(FlowElementsContainer container) {
        for (FlowElement element : container.getFlowElements()) {
            String label = element.getName() == null ? element.getId() : element.getName();
            if (!element.getExecutionListeners().isEmpty()) throw forbidden("слушатели (listeners) у «" + label + "»");
            if (element instanceof Activity activity && activity.getLoopCharacteristics() != null
                    && activity.getLoopCharacteristics().getHandler() != null) {
                throw forbidden("обработчик коллекции у «" + label + "»");
            }
            if (element instanceof ScriptTask) throw forbidden("задача-сценарий «" + label + "»");
            if (element instanceof SendTask) throw forbidden("задача отправки «" + label + "»");
            if (element instanceof BusinessRuleTask) throw forbidden("задача бизнес-правила «" + label + "»");
            if (element instanceof ServiceTask serviceTask) checkAutoStep(serviceTask, label);
            if (element instanceof UserTask userTask) {
                if (!userTask.getTaskListeners().isEmpty()) throw forbidden("слушатели (listeners) у «" + label + "»");
                checkEscalation(userTask, label);
            }
            if (element instanceof FlowElementsContainer nested) checkElements(nested);
        }
    }

    private void checkAutoStep(ServiceTask task, String label) {
        boolean platformStep = task.getClass() == ServiceTask.class
                && (task.getType() == null || task.getType().isBlank())
                && ImplementationType.IMPLEMENTATION_TYPE_DELEGATEEXPRESSION.equals(task.getImplementationType())
                && AutoStep.EXPRESSION.equals(task.getImplementation())
                && task.getFieldExtensions().isEmpty();
        if (!platformStep) {
            throw new InvalidProcessDefinitionException("Сервисная задача «" + label
                    + "»: разрешены только автошаги платформы. Выберите действие автошага в редакторе.");
        }
        String action = FlowableAttributes.read(task, "autoAction");
        if (action == null || !AutoStep.ACTIONS.contains(action)) {
            throw new InvalidProcessDefinitionException(
                    "Автошаг «" + label + "»: выберите действие: проверка, уведомление или документ.");
        }
        String required = FlowableAttributes.read(task, "autoRequired");
        if (AutoStep.CHECK.equals(action)) {
            if (required == null) {
                throw new InvalidProcessDefinitionException(
                        "Автошаг «" + label + "»: перечислите обязательные переменные для проверки.");
            }
            for (String name : required.split(",")) {
                if (!VARIABLE.matcher(name.trim()).matches()) {
                    throw new InvalidProcessDefinitionException(
                            "Автошаг «" + label + "»: неверное имя переменной «" + name.trim() + "».");
                }
            }
        }
        String result = FlowableAttributes.read(task, "autoResultVariable");
        if (result != null && (!VARIABLE.matcher(result).matches() || "initiator".equals(result)
                || AutoStep.BEAN.equals(result))) {
            throw new InvalidProcessDefinitionException(
                    "Автошаг «" + label + "»: неверное имя переменной результата.");
        }
        String recipient = FlowableAttributes.read(task, "autoRecipient");
        if (recipient != null && !"initiator".equals(recipient)
                && !(recipient.startsWith(AutoStep.GROUP_PREFIX)
                && !recipient.substring(AutoStep.GROUP_PREFIX.length()).isBlank())) {
            throw new InvalidProcessDefinitionException(
                    "Автошаг «" + label + "»: получатель должен быть initiator или group:<группа>.");
        }
        String template = FlowableAttributes.read(task, "autoDocument");
        if (template != null && !AutoStep.DOCUMENT_TEMPLATES.contains(template)) {
            throw new InvalidProcessDefinitionException("Автошаг «" + label + "»: неизвестный шаблон документа.");
        }
    }

    private void checkEscalation(UserTask task, String label) {
        String after = FlowableAttributes.read(task, "escalateAfter");
        boolean target = FlowableAttributes.read(task, "escalationUser") != null
                || FlowableAttributes.read(task, "escalationGroup") != null;
        if (after == null && !target) return;
        if (task.getDueDate() == null || task.getDueDate().isBlank()) {
            throw new InvalidProcessDefinitionException(
                    "Задача «" + label + "»: для эскалации задайте срок (SLA).");
        }
        if (!target) {
            throw new InvalidProcessDefinitionException(
                    "Задача «" + label + "»: укажите, кому передать просроченную задачу (группа или пользователь).");
        }
        if (after != null) {
            try {
                if (Duration.parse(after).isNegative()) throw new DateTimeParseException("negative", after, 0);
            } catch (DateTimeParseException exception) {
                throw new InvalidProcessDefinitionException("Задача «" + label
                        + "»: неверная задержка эскалации «" + after + "». Используйте ISO 8601: PT1H или P1D.");
            }
        }
    }

    /** Looks at every attribute and text of the file, wherever the engine could read an expression from. */
    private static void checkExpressions(Node node) {
        NamedNodeMap attributes = node.getAttributes();
        if (attributes != null) {
            for (int i = 0; i < attributes.getLength(); i++) checkExpression(attributes.item(i).getNodeValue());
        }
        // The text of documentation is never evaluated (it holds the form schema); nested elements are checked.
        boolean documentation = node.getNodeType() == Node.ELEMENT_NODE && BPMN_NS.equals(node.getNamespaceURI())
                && "documentation".equals(node.getLocalName());
        StringBuilder text = new StringBuilder();
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeType() == Node.TEXT_NODE || child.getNodeType() == Node.CDATA_SECTION_NODE) {
                // Adjacent text and CDATA sections form one value for the engine.
                text.append(child.getNodeValue());
            } else if (child.getNodeType() == Node.ELEMENT_NODE) {
                checkExpressions(child);
            }
        }
        if (!documentation) checkExpression(text.toString());
    }

    /** Checks the code of every ${...} and #{...} part of the value; the text around them is literal. */
    static void checkExpression(String value) {
        if (value == null) return;
        int length = value.length();
        int index = 0;
        while (index < length - 1) {
            char start = value.charAt(index);
            if ((start != '$' && start != '#') || value.charAt(index + 1) != '{') {
                index++;
                continue;
            }
            StringBuilder code = new StringBuilder("{");
            index += 2;
            int depth = 1;
            while (index < length && depth > 0) {
                char current = value.charAt(index);
                if (current == '\'' || current == '"') {
                    // String literals are data: replace them with an empty one.
                    index++;
                    while (index < length && value.charAt(index) != current) {
                        index += value.charAt(index) == '\\' ? 2 : 1;
                    }
                    index++;
                    code.append("''");
                    continue;
                }
                if (current == '{') depth++;
                if (current == '}') depth--;
                boolean blank = Character.isWhitespace(current) || Character.isSpaceChar(current)
                        || Character.isISOControl(current);
                code.append(blank ? ' ' : current);
                index++;
            }
            if (!isSafeCode(code.toString())) {
                throw new InvalidProcessDefinitionException("Выражение «"
                        + (value.length() <= 120 ? value : value.substring(0, 120) + "…")
                        + "» не разрешено: в условиях можно сравнивать переменные, но нельзя вызывать методы "
                        + "и обращаться по индексу.");
            }
        }
    }

    /** No index access, no "class" and no parenthesis that would be a method or function call. */
    private static boolean isSafeCode(String code) {
        if (FORBIDDEN.matcher(code).find()) return false;
        for (int open = code.indexOf('('); open >= 0; open = code.indexOf('(', open + 1)) {
            int end = skipSpacesBack(code, open - 1);
            if (end < 0) return false;
            if (BEFORE_GROUP.indexOf(code.charAt(end)) >= 0) continue;
            int begin = end;
            while (begin >= 0 && Character.isJavaIdentifierPart(code.charAt(begin))) begin--;
            if (!OPERATORS.contains(code.substring(begin + 1, end + 1))) return false;
            int before = skipSpacesBack(code, begin);
            if (before >= 0 && code.charAt(before) == '.') return false;
        }
        return true;
    }

    private static int skipSpacesBack(String code, int index) {
        while (index >= 0 && code.charAt(index) == ' ') index--;
        return index;
    }

    private static InvalidProcessDefinitionException forbidden(String what) {
        return new InvalidProcessDefinitionException("Диаграмма содержит " + what
                + ": такие элементы выполняют произвольный код и запрещены. Используйте автошаги платформы.");
    }

    private static Document parseDocument(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new InputSource(new StringReader(xml)));
        } catch (SAXException | IOException exception) {
            throw new InvalidProcessDefinitionException(
                    "Файл BPMN не является корректным XML или содержит запрещённые объявления (DOCTYPE).");
        } catch (ParserConfigurationException exception) {
            throw new IllegalStateException("XML parser is not configured", exception);
        }
    }
}
