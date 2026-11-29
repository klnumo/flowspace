package kz.kaznu.diplom.processplatform.api.dto;

import java.util.List;

public record FormFieldResponse(
        String id,
        String label,
        String type,
        boolean required,
        Integer minLength,
        Integer maxLength,
        Double minimum,
        Double maximum,
        List<Object> options) {
}
