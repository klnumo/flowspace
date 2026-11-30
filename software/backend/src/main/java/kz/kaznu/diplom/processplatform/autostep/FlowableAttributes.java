package kz.kaznu.diplom.processplatform.autostep;

import org.flowable.bpmn.model.BaseElement;

/** The platform's own {@code flowable:*} attributes of BPMN elements. */
public final class FlowableAttributes {

    public static final String NAMESPACE = "http://flowable.org/bpmn";

    private FlowableAttributes() {
    }

    /** Trimmed attribute value, or null when absent or blank. */
    public static String read(BaseElement element, String name) {
        if (element == null) return null;
        String value = element.getAttributeValue(NAMESPACE, name);
        return value == null || value.isBlank() ? null : value.trim();
    }
}
