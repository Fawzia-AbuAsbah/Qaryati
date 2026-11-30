package com.qaryati.integration.demo;

import com.qaryati.security.entity.Role;
import com.qaryati.security.entity.User;
import java.util.List;
import java.util.Set;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Synthetic account definitions for an explicitly approved disposable demo
 * database. This helper neither connects to a database nor contains passwords.
 */
public final class SyntheticDemoFixtures {
    private static final Set<String> ROLES = Set.of("ADMIN", "EDITOR", "VIEWER");

    private SyntheticDemoFixtures() { }

    public record Account(String username, String email, String displayName, String roleCode) { }

    public static List<Account> accounts(String runId) {
        if (runId == null || !runId.matches("[a-z0-9]{6,32}")) {
            throw new IllegalArgumentException("Synthetic demo run ID must be 6-32 lowercase letters or digits");
        }
        return List.of(
                account("admin", "ADMIN", runId),
                account("editor", "EDITOR", runId),
                account("viewer", "VIEWER", runId));
    }

    public static User enabledUser(Account account, Role role, CharSequence runtimePassword,
            PasswordEncoder passwordEncoder) {
        if (account == null || role == null || runtimePassword == null || passwordEncoder == null
                || runtimePassword.toString().isBlank() || !account.roleCode().equals(role.getCode())
                || !ROLES.contains(account.roleCode())) {
            throw new IllegalArgumentException("Invalid synthetic demo account inputs");
        }
        User user = new User(account.username(), account.email(), passwordEncoder.encode(runtimePassword),
                account.displayName());
        user.addRole(role);
        return user;
    }

    private static Account account(String prefix, String role, String runId) {
        return new Account("demo-" + prefix + "-" + runId,
                "demo-" + prefix + "." + runId + "@example.invalid",
                "Synthetic Demo " + role,
                role);
    }
}
