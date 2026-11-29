package kz.kaznu.diplom.processplatform.ai;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ProcessDraftRequest(
        @NotBlank @Size(max = 8000) String description) {
}
