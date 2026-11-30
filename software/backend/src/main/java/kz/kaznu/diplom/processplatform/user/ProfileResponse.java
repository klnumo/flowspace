package kz.kaznu.diplom.processplatform.user;

import java.util.List;

public record ProfileResponse(
        String userId,
        String username,
        String displayName,
        String email,
        String tenantId,
        List<String> groups,
        boolean canWrite,
        boolean tenantAdmin,
        Stats stats,
        Preferences preferences,
        boolean emailAvailable,
        List<String> notificationTypes) {

    /**
     * @param openTasks      tasks assigned to the user now
     * @param availableTasks unclaimed tasks the user or their groups may take
     */
    public record Stats(
            long openTasks,
            long overdueTasks,
            long availableTasks,
            long completedTasks,
            long runningProcesses,
            long finishedProcesses) {
    }
}
