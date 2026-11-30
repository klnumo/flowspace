package kz.kaznu.diplom.processplatform.autostep;

import kz.kaznu.diplom.processplatform.api.InvalidProcessDefinitionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BpmnDeploymentValidatorTest {

    private final BpmnDeploymentValidator validator = new BpmnDeploymentValidator();

    private static String process(String body) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                             xmlns:flowable="http://flowable.org/bpmn"
                             xmlns:activiti="http://activiti.org/bpmn"
                             targetNamespace="urn:test">
                  <process id="p" name="P" isExecutable="true">
                    <startEvent id="s"/>
                    %s
                    <endEvent id="e"/>
                  </process>
                </definitions>
                """.formatted(body);
    }

    private static String condition(String expression) {
        return process("<sequenceFlow id=\"f\" sourceRef=\"s\" targetRef=\"e\">"
                + "<conditionExpression xsi:type=\"tFormalExpression\"><![CDATA[" + expression
                + "]]></conditionExpression></sequenceFlow>");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "${approved}", "${!approved}", "${amount > 1000 && (urgent || days <= 3)}",
            "${not (approved)}", "${decision == 'approve (now)'}", "${a and (b or c)}",
            "${empty comment}", "#{count * (price + 1) > 5}", "${name == \"x.y()\"}"})
    void acceptsComparisons(String expression) {
        assertDoesNotThrow(() -> validator.validate(condition(expression)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "${''.getClass().forName('java.lang.Runtime')}",
            "${execution.setVariable('a', 1)}",
            "${\"\".class.classLoader}",
            "${''['cla'.concat('ss')]}",
            "${environment.getProperty('DB_PASSWORD')}",
            "${a.not()}",
            "${a.empty ()}",
            "${x.toString ()}",
            "${fn:escape(x)}",
            "${variables:get('x')}",
            "text 'quoted ${x.toString()} text'",
            "${ok} it's ${x.run()}",
            "${'}' += x.hashCode()}",
            "#{x.wait()}"})
    void rejectsMethodCallsAndIndexAccess(String expression) {
        assertThrows(InvalidProcessDefinitionException.class, () -> validator.validate(condition(expression)));
    }

    @Test
    void rejectsExpressionsHiddenInOtherElements() {
        for (String body : List.of(
                "<userTask id=\"t\" flowable:assignee=\"${x.toString()}\"/>",
                "<textAnnotation id=\"n\"><sequenceFlow id=\"f\" sourceRef=\"s\" targetRef=\"e\">"
                        + "<conditionExpression>${x.toString()}</conditionExpression></sequenceFlow></textAnnotation>",
                "<userTask id=\"t\"><documentation><x flowable:y=\"${x.toString()}\"/></documentation></userTask>",
                "<userTask id=\"t\" flowable:dueDate=\"&#36;{x.toString()}\"/>")) {
            assertThrows(InvalidProcessDefinitionException.class, () -> validator.validate(process(body)), body);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "<scriptTask id=\"t\" scriptFormat=\"juel\"><script>1</script></scriptTask>",
            "<serviceTask id=\"t\" flowable:type=\"shell\"/>",
            "<serviceTask id=\"t\" flowable:type=\"http\"/>",
            "<serviceTask id=\"t\" flowable:type=\"mail\"/>",
            "<serviceTask id=\"t\" flowable:class=\"java.lang.String\"/>",
            "<serviceTask id=\"t\" activiti:class=\"java.lang.String\"/>",
            "<serviceTask id=\"t\" flowable:expression=\"${1}\"/>",
            "<serviceTask id=\"t\" flowable:delegateExpression=\"${other}\" flowable:autoAction=\"check\"/>",
            "<serviceTask id=\"t\"/>",
            "<serviceTask id=\"t\" flowable:delegateExpression=\"${platformAutoStep}\"/>",
            "<serviceTask id=\"t\" flowable:delegateExpression=\"${platformAutoStep}\" flowable:autoAction=\"check\"/>",
            "<subProcess id=\"sub\"><scriptTask id=\"t\"><script>1</script></scriptTask></subProcess>",
            "<sendTask id=\"t\" flowable:type=\"mail\"/>",
            "<userTask id=\"t\"><extensionElements><flowable:taskListener event=\"create\" class=\"a.B\"/>"
                    + "</extensionElements></userTask>",
            "<userTask id=\"t\"><extensionElements><flowable:executionListener event=\"start\" class=\"a.B\"/>"
                    + "</extensionElements></userTask>",
            "<userTask id=\"t\" flowable:escalationGroup=\"deans\"/>",
            "<userTask id=\"t\" flowable:dueDate=\"P1D\" flowable:escalateAfter=\"PT1H\"/>",
            "<userTask id=\"t\" flowable:dueDate=\"P1D\" flowable:escalationGroup=\"d\" flowable:escalateAfter=\"soon\"/>"})
    void rejectsCodeExecutionAndIncompleteSettings(String body) {
        assertThrows(InvalidProcessDefinitionException.class, () -> validator.validate(process(body)));
    }

    @Test
    void rejectsDoctype() {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><d>&x;</d>";
        assertThrows(InvalidProcessDefinitionException.class, () -> validator.validate(xml));
    }

    @Test
    void acceptsAllBundledTemplates() throws IOException {
        Path templates = Path.of("..", "frontend", "src", "templates");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.isDirectory(templates), "frontend sources not present");
        try (var files = Files.list(templates)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".bpmn")).toList()) {
                String xml = Files.readString(file);
                assertDoesNotThrow(() -> validator.validate(xml), file.toString());
            }
        }
    }
}
