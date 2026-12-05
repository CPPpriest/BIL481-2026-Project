package core;

import java.util.Set;

public record Finding(String id, PackageId packageId, String category, String severity, String message,
                      Set<String> aliases) {

    public Finding {
        aliases = Set.copyOf(aliases);
    }

    public Finding(String id, PackageId packageId, String category, String severity, String message) {
        this(id, packageId, category, severity, message, Set.of());
    }
}
