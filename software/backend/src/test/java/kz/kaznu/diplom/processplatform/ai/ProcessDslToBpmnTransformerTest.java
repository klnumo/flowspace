package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;

class ProcessDslToBpmnTransformerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ProcessDslValidator validator;
    private ProcessDslToBpmnTransformer transformer;

    @BeforeEach
    void setUp() {
        validator = new ProcessDslValidator(objectMapper);
        transformer = new ProcessDslToBpmnTransformer();
    }

    @Test
    void convertsValidatedDslToWellFormedBpmnWithHumanReviewWarning() throws Exception {
        var dsl = validator.validate("""
                {
                  "schemaVersion":"1.0",
                  "process":{"key":"approvalFlow","name":"Согласование & проверка","version":1},
                  "roles":[{"id":"manager","name":"Согласующий"}],
                  "fields":[],
                  "elements":[
                    {"id":"start","type":"startEvent","name":"Начало"},
                    {"id":"review","type":"userTask","name":"Проверить","roleRef":"manager"},
                    {"id":"end","type":"endEvent","name":"Готово"}
                  ],
                  "flows":[
                    {"id":"toReview","sourceRef":"start","targetRef":"review"},
                    {"id":"toEnd","sourceRef":"review","targetRef":"end"}
                  ]
                }
                """);

        String xml = transformer.transform(dsl);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        var document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));

        assertThat(document.getElementsByTagNameNS("*", "process").getLength()).isEqualTo(1);
        assertThat(document.getElementsByTagNameNS("*", "userTask").getLength()).isEqualTo(1);
        String flowableNs = "http://flowable.org/bpmn";
        assertThat(((org.w3c.dom.Element) document.getElementsByTagNameNS("*", "startEvent").item(0))
                .getAttributeNS(flowableNs, "initiator")).isEqualTo("initiator");
        assertThat(((org.w3c.dom.Element) document.getElementsByTagNameNS("*", "userTask").item(0))
                .getAttributeNS(flowableNs, "assignee")).isEqualTo("${initiator}");
        assertThat(xml).contains("Согласование &amp; проверка", "Role: Согласующий (manager)");
        assertThat(transformer.warnings(dsl))
                .anySatisfy(warning -> assertThat(warning).contains("не привязана к группе"))
                .anySatisfy(warning -> assertThat(warning).contains("не опубликован"));
    }
}
