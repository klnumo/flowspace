package kz.kaznu.diplom.processplatform.ai;

import java.time.Duration;

/**
 * One model answer inside a drafting request, used by logs and the offline evaluation.
 *
 * @param number      1 for the first draft, 2 and more for corrections
 * @param error       validation errors of this answer, null when it was accepted
 * @param waitedTotal time spent on rate limit pauses since the request started
 */
record DraftAttempt(int number, String provider, String model, String error, Duration waitedTotal) {

    boolean valid() {
        return error == null;
    }
}
