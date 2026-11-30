package kz.kaznu.diplom.processplatform.user;

import java.util.List;

/** What other users of the organisation may know about a colleague: no e-mail address. */
public record ColleagueResponse(String userId, String username, String displayName, List<String> groups) {
}
