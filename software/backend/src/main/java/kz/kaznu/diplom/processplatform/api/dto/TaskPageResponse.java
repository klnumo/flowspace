package kz.kaznu.diplom.processplatform.api.dto;

import java.util.List;

public record TaskPageResponse(
        int page,
        int size,
        boolean hasNext,
        long overdueTotal,
        List<TaskResponse> items) {
}
