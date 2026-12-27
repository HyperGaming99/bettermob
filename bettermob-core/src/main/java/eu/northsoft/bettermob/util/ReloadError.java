package eu.northsoft.bettermob.util;

import org.yaml.snakeyaml.error.MarkedYAMLException;

public record ReloadError(String file, String path, String message) {
    public static ReloadError of(String file, String path, Exception cause) {
        if (cause instanceof MarkedYAMLException yaml && yaml.getProblemMark() != null) {
            return new ReloadError(file, path, yaml.getProblem() + " (line " + (yaml.getProblemMark().getLine() + 1)
                    + ", column " + (yaml.getProblemMark().getColumn() + 1) + ")");
        }
        String message = cause.getMessage();
        return new ReloadError(file, path, message == null || message.isBlank() ? cause.getClass().getSimpleName() : message);
    }

    @Override
    public String toString() {
        return file + (path == null || path.isEmpty() ? "" : " [" + path + "]") + ": " + message;
    }
}
