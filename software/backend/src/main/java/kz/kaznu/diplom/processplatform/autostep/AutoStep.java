package kz.kaznu.diplom.processplatform.autostep;

import java.util.Set;

/**
 * Names used in BPMN by automatic steps: a service task with
 * {@code flowable:delegateExpression="${platformAutoStep}"} and {@code flowable:autoAction}.
 */
public final class AutoStep {

    /** The only bean that BPMN expressions can reach. */
    public static final String BEAN = "platformAutoStep";
    public static final String EXPRESSION = "${" + BEAN + "}";

    public static final String CHECK = "check";
    public static final String NOTIFY = "notify";
    public static final String DOCUMENT = "document";
    public static final Set<String> ACTIONS = Set.of(CHECK, NOTIFY, DOCUMENT);
    public static final Set<String> DOCUMENT_TEMPLATES = Set.of(
            DocumentGenerator.STUDY_CERTIFICATE, DocumentGenerator.SUMMARY);

    public static final String GROUP_PREFIX = "group:";
    public static final String DEFAULT_RESULT_VARIABLE = "checkPassed";

    private AutoStep() {
    }
}
