package kz.kaznu.diplom.processplatform.billing;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.CurrentUserResolver;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {

    public record ChangePlanRequest(@NotNull Plan plan) {
    }

    private final BillingService billing;
    private final CurrentUserResolver users;

    public BillingController(BillingService billing, CurrentUserResolver users) {
        this.billing = billing;
        this.users = users;
    }

    @GetMapping
    public BillingResponse overview(Authentication authentication) {
        return billing.overview(users.resolve(authentication));
    }

    /** Demonstration only: no payment details are requested and nothing is charged. */
    @PutMapping("/plan")
    public BillingResponse changePlan(
            Authentication authentication,
            @Valid @RequestBody ChangePlanRequest request) {
        CurrentUser user = users.resolve(authentication);
        billing.changePlan(user, request.plan());
        return billing.overview(user);
    }
}
