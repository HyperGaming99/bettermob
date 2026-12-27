package eu.northsoft.bettermob.util;

import java.util.List;
import java.util.Map;

public record ReloadReport(int updated, Map<String, ReloadDiff> diffs, int affectedLiving, List<ReloadError> errors) {
    public ReloadReport(int updated, Map<String, ReloadDiff> diffs, int affectedLiving) {
        this(updated, diffs, affectedLiving, List.of());
    }

    public static ReloadReport rejected(List<ReloadError> errors) {
        return new ReloadReport(0, Map.of(), 0, List.copyOf(errors));
    }

    public boolean isRejected() {
        return !errors.isEmpty();
    }
}
